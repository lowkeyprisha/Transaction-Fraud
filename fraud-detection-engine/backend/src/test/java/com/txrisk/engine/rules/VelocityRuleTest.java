package com.txrisk.engine.rules;

import static com.txrisk.engine.TestTransactions.NOON;
import static com.txrisk.engine.TestTransactions.config;
import static com.txrisk.engine.TestTransactions.tx;
import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import com.txrisk.engine.AccountContext;
import com.txrisk.engine.RuleResult;

class VelocityRuleTest {

    private final VelocityRule rule = new VelocityRule();

    private static AccountContext withPriorEvents(int count, long spacingSeconds) {
        List<Instant> events = new ArrayList<>();
        for (int i = 1; i <= count; i++) {
            events.add(NOON.minusSeconds(i * spacingSeconds));
        }
        return AccountContext.builder("ACC-TEST-0001").recentEvents(events).build();
    }

    @Test
    @DisplayName("normal: a single transaction never trips the velocity window")
    void firstTransactionPasses() {
        RuleResult result = rule.evaluate(tx().build(), AccountContext.empty("ACC-TEST-0001"), config(rule));
        assertThat(result.triggered()).isFalse();
        assertThat(result.details()).containsEntry("transactionsInWindow", 1);
    }

    @Test
    @DisplayName("boundary: exactly N transactions in the window is allowed")
    void exactlyAtLimitPasses() {
        RuleResult result = rule.evaluate(tx().build(), withPriorEvents(4, 10), config(rule));
        assertThat(result.triggered()).isFalse();
        assertThat(result.details()).containsEntry("transactionsInWindow", 5);
    }

    @Test
    @DisplayName("fraud: N+1 transactions inside the window trigger with base severity 0.75")
    void oneOverLimitTriggers() {
        RuleResult result = rule.evaluate(tx().build(), withPriorEvents(5, 10), config(rule));
        assertThat(result.triggered()).isTrue();
        assertThat(result.severity()).isEqualTo(0.75);
        assertThat(result.explanation()).contains("6 transactions in 60s");
    }

    @Test
    @DisplayName("fraud: severity escalates with the size of the burst and saturates at 1.0")
    void severityEscalates() {
        assertThat(rule.evaluate(tx().build(), withPriorEvents(7, 5), config(rule)).severity()).isEqualTo(0.85);
        assertThat(rule.evaluate(tx().build(), withPriorEvents(30, 1), config(rule)).severity()).isEqualTo(1.0);
    }

    @Test
    @DisplayName("boundary: events older than the sliding window are ignored")
    void eventsOutsideWindowIgnored() {
        // 10 prior events, 61s..610s ago: all outside a 60s window
        RuleResult result = rule.evaluate(tx().build(), withPriorEvents(10, 61), config(rule));
        assertThat(result.triggered()).isFalse();
    }

    @Test
    @DisplayName("boundary: an event exactly windowSeconds ago is still inside the window")
    void windowIsInclusive() {
        List<Instant> events = List.of(NOON.minusSeconds(60), NOON.minusSeconds(30));
        AccountContext ctx = AccountContext.builder("A").recentEvents(events).build();
        RuleResult result = rule.evaluate(tx().build(), ctx, config(rule, Map.of("maxTransactions", 2)));
        assertThat(result.triggered()).isTrue();
    }

    @Test
    @DisplayName("config: thresholds are read from the live rule config")
    void honoursConfiguredThresholds() {
        AccountContext ctx = withPriorEvents(3, 100); // 100..300s ago
        assertThat(rule.evaluate(tx().build(), ctx, config(rule)).triggered()).isFalse();
        RuleResult wide = rule.evaluate(tx().build(), ctx,
                config(rule, Map.of("windowSeconds", 600, "maxTransactions", 3)));
        assertThat(wide.triggered()).isTrue();
    }
}

package com.txrisk.engine.rules;

import static com.txrisk.engine.TestTransactions.NOON;
import static com.txrisk.engine.TestTransactions.config;
import static com.txrisk.engine.TestTransactions.tx;
import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import com.txrisk.engine.AccountContext;
import com.txrisk.engine.RuleResult;

class DuplicateTransactionRuleTest {

    private final DuplicateTransactionRule rule = new DuplicateTransactionRule();

    private static AccountContext identicalSecondsAgo(long seconds) {
        return AccountContext.builder("ACC-TEST-0001").lastIdenticalAt(NOON.minusSeconds(seconds)).build();
    }

    @Test
    @DisplayName("normal: no identical charge seen before")
    void noPriorIdentical() {
        RuleResult result = rule.evaluate(tx().build(), AccountContext.empty("ACC-TEST-0001"), config(rule));
        assertThat(result.triggered()).isFalse();
    }

    @Test
    @DisplayName("fraud: identical charge 15s later is a duplicate")
    void duplicateWithinWindow() {
        RuleResult result = rule.evaluate(tx().amount(129.99).build(), identicalSecondsAgo(15), config(rule));
        assertThat(result.triggered()).isTrue();
        assertThat(result.severity()).isEqualTo(1.0);
        assertThat(result.explanation()).contains("$129.99").contains("15.0s");
    }

    @Test
    @DisplayName("explanation: amounts are shown in the transaction's own currency")
    void explanationUsesTransactionCurrency() {
        RuleResult euro = rule.evaluate(tx().amount(38.50).currency("EUR").build(), identicalSecondsAgo(25), config(rule));
        assertThat(euro.explanation()).contains("€38.50").doesNotContain("$");
        RuleResult sgd = rule.evaluate(tx().amount(1234.5).currency("SGD").build(), identicalSecondsAgo(25), config(rule));
        assertThat(sgd.explanation()).contains("SGD 1,234.50");
    }

    @Test
    @DisplayName("boundary: exactly at the window edge still counts as a duplicate")
    void windowEdgeInclusive() {
        assertThat(rule.evaluate(tx().build(), identicalSecondsAgo(120), config(rule)).triggered()).isTrue();
    }

    @Test
    @DisplayName("boundary: one second past the window is a legitimate repeat purchase")
    void outsideWindowPasses() {
        RuleResult result = rule.evaluate(tx().build(), identicalSecondsAgo(121), config(rule));
        assertThat(result.triggered()).isFalse();
        assertThat(result.explanation()).contains("121s ago");
    }

    @Test
    @DisplayName("config: a wider window catches slower replays")
    void configurableWindow() {
        AccountContext ctx = identicalSecondsAgo(250);
        assertThat(rule.evaluate(tx().build(), ctx, config(rule)).triggered()).isFalse();
        assertThat(rule.evaluate(tx().build(), ctx, config(rule, Map.of("windowSeconds", 300))).triggered()).isTrue();
    }
}

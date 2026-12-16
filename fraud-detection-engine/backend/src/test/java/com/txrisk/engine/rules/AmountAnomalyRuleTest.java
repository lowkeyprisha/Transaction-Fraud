package com.txrisk.engine.rules;

import static com.txrisk.engine.TestTransactions.config;
import static com.txrisk.engine.TestTransactions.tx;
import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import com.txrisk.engine.AccountContext;
import com.txrisk.engine.RuleResult;

class AmountAnomalyRuleTest {

    private final AmountAnomalyRule rule = new AmountAnomalyRule();

    private static AccountContext history(double... amounts) {
        return AccountContext.builder("ACC-TEST-0001").amountHistory(amounts).build();
    }

    private static final AccountContext TYPICAL = history(40, 55, 48, 62, 45, 51, 58, 41); // mean 50

    @Test
    @DisplayName("normal: an amount in line with the rolling mean passes")
    void typicalAmountPasses() {
        RuleResult result = rule.evaluate(tx().amount(60).build(), TYPICAL, config(rule));
        assertThat(result.triggered()).isFalse();
        assertThat((double) result.details().get("ratio")).isCloseTo(1.2, org.assertj.core.data.Offset.offset(0.01));
    }

    @Test
    @DisplayName("boundary: exactly K x mean triggers with severity 0.6")
    void exactlyMultiplierTriggers() {
        RuleResult result = rule.evaluate(tx().amount(250).build(), TYPICAL, config(rule));
        assertThat(result.triggered()).isTrue();
        assertThat(result.severity()).isEqualTo(0.6);
        assertThat(result.explanation()).contains("5.0x the rolling mean");
    }

    @Test
    @DisplayName("boundary: just below K x mean is only a soft z-score signal")
    void justBelowMultiplierIsSoftSignal() {
        RuleResult result = rule.evaluate(tx().amount(249).build(), TYPICAL, config(rule));
        assertThat(result.triggered()).isTrue();
        assertThat(result.severity()).isEqualTo(0.35); // z-score >> 3 but ratio < 5
        assertThat(result.explanation()).contains("z-score");
    }

    @Test
    @DisplayName("fraud: severity rises with the ratio and saturates at 1.0")
    void severityScalesWithRatio() {
        assertThat(rule.evaluate(tx().amount(450).build(), TYPICAL, config(rule)).severity()).isEqualTo(0.8);
        assertThat(rule.evaluate(tx().amount(5000).build(), TYPICAL, config(rule)).severity()).isEqualTo(1.0);
    }

    @Test
    @DisplayName("fraud: crossing the hard limit triggers even without history")
    void hardLimitWithoutHistory() {
        RuleResult result = rule.evaluate(tx().amount(10_000).build(), AccountContext.empty("A"), config(rule));
        assertThat(result.triggered()).isTrue();
        assertThat(result.severity()).isEqualTo(0.85);
        assertThat(result.explanation()).contains("high-value limit");
    }

    @Test
    @DisplayName("boundary: one cent under the hard limit with no history passes")
    void belowHardLimitWithoutHistoryPasses() {
        RuleResult result = rule.evaluate(tx().amount(9_999.99).build(), AccountContext.empty("A"), config(rule));
        assertThat(result.triggered()).isFalse();
        assertThat(result.explanation()).contains("Insufficient history");
    }

    @Test
    @DisplayName("fraud: hard limit and multiplier together give maximum severity")
    void hardLimitAndMultiplier() {
        RuleResult result = rule.evaluate(tx().amount(12_000).build(), TYPICAL, config(rule));
        assertThat(result.severity()).isEqualTo(1.0);
    }

    @Test
    @DisplayName("boundary: below minHistory the ratio test is not applied")
    void requiresMinimumHistory() {
        RuleResult result = rule.evaluate(tx().amount(900).build(), history(50, 50, 50, 50), config(rule));
        assertThat(result.triggered()).isFalse();
    }

    @Test
    @DisplayName("normal: constant history (std dev 0) does not divide by zero")
    void zeroVarianceHistory() {
        RuleResult result = rule.evaluate(tx().amount(60).build(), history(50, 50, 50, 50, 50, 50), config(rule));
        assertThat(result.triggered()).isFalse();
        assertThat(result.details()).containsEntry("zScore", 0.0);
    }

    @Test
    @DisplayName("config: a lower hard limit is honoured")
    void configurableHardLimit() {
        RuleResult result = rule.evaluate(tx().amount(600).build(), AccountContext.empty("A"),
                config(rule, Map.of("hardLimit", 500)));
        assertThat(result.triggered()).isTrue();
    }
}

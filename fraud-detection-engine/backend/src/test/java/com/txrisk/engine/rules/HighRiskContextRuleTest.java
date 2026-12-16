package com.txrisk.engine.rules;

import static com.txrisk.engine.TestTransactions.config;
import static com.txrisk.engine.TestTransactions.tx;
import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.Map;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import com.txrisk.engine.AccountContext;
import com.txrisk.engine.RuleResult;

class HighRiskContextRuleTest {

    // New York (lon -74 => UTC-5 solar offset): 17:00Z = 12:00 local, 07:00Z = 02:00 local
    private static final Instant NYC_NOON = Instant.parse("2026-03-10T17:00:00Z");
    private static final Instant NYC_2AM = Instant.parse("2026-03-10T07:00:00Z");
    private static final Instant NYC_5AM = Instant.parse("2026-03-10T10:00:00Z");

    private final HighRiskContextRule rule = new HighRiskContextRule();
    private final AccountContext ctx = AccountContext.empty("ACC-TEST-0001");

    @Test
    @DisplayName("normal: a daytime grocery purchase carries no contextual risk")
    void daytimeGrocery() {
        RuleResult result = rule.evaluate(tx().at(NYC_NOON).build(), ctx, config(rule));
        assertThat(result.triggered()).isFalse();
        assertThat(result.details()).containsEntry("localHour", 12);
    }

    @Test
    @DisplayName("fraud: high-risk merchant category alone gives severity 0.5")
    void highRiskCategory() {
        RuleResult result = rule.evaluate(tx().at(NYC_NOON).category("CRYPTO_EXCHANGE").build(), ctx, config(rule));
        assertThat(result.triggered()).isTrue();
        assertThat(result.severity()).isEqualTo(0.5);
    }

    @Test
    @DisplayName("fraud: high-value purchase at 02:00 local gives severity 0.7")
    void nightHighValue() {
        RuleResult result = rule.evaluate(tx().at(NYC_2AM).amount(1_500).build(), ctx, config(rule));
        assertThat(result.triggered()).isTrue();
        assertThat(result.severity()).isEqualTo(0.7);
        assertThat(result.explanation()).contains("Night-time");
    }

    @Test
    @DisplayName("fraud: both signals combined give maximum severity")
    void combined() {
        RuleResult result = rule.evaluate(tx().at(NYC_2AM).amount(5_000).category("WIRE_TRANSFER").build(), ctx,
                config(rule));
        assertThat(result.severity()).isEqualTo(1.0);
    }

    @Test
    @DisplayName("boundary: night purchase one cent below the threshold passes")
    void nightBelowThreshold() {
        assertThat(rule.evaluate(tx().at(NYC_2AM).amount(999.99).build(), ctx, config(rule)).triggered()).isFalse();
        assertThat(rule.evaluate(tx().at(NYC_2AM).amount(1_000).build(), ctx, config(rule)).triggered()).isTrue();
    }

    @Test
    @DisplayName("boundary: the night window end hour is exclusive (05:00 is not night)")
    void nightWindowEndExclusive() {
        assertThat(rule.evaluate(tx().at(NYC_5AM).amount(5_000).build(), ctx, config(rule)).triggered()).isFalse();
    }

    @Test
    @DisplayName("local time is derived from longitude (Tokyo is UTC+9)")
    void localHourFromLongitude() {
        RuleResult result = rule.evaluate(tx().location(35.6762, 139.6503, "JP")
                .at(Instant.parse("2026-03-10T12:00:00Z")).build(), ctx, config(rule));
        assertThat(result.details()).containsEntry("localHour", 21);
    }

    @Test
    @DisplayName("night windows may wrap around midnight")
    void wrapAroundWindow() {
        assertThat(HighRiskContextRule.isNight(23, 22, 5)).isTrue();
        assertThat(HighRiskContextRule.isNight(3, 22, 5)).isTrue();
        assertThat(HighRiskContextRule.isNight(12, 22, 5)).isFalse();
        assertThat(HighRiskContextRule.isNight(4, 4, 4)).isFalse();
    }

    @Test
    @DisplayName("config: the high-risk category list is editable at runtime")
    void configurableCategories() {
        var gamblingOnly = config(rule, Map.of("highRiskCategories", "GAMBLING"));
        assertThat(rule.evaluate(tx().at(NYC_NOON).category("CRYPTO_EXCHANGE").build(), ctx, gamblingOnly)
                .triggered()).isFalse();
        assertThat(rule.evaluate(tx().at(NYC_NOON).category("GAMBLING").build(), ctx, gamblingOnly)
                .triggered()).isTrue();
    }
}

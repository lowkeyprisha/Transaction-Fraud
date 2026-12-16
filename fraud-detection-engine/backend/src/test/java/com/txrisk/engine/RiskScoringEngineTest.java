package com.txrisk.engine;

import static com.txrisk.engine.TestTransactions.NOON;
import static com.txrisk.engine.TestTransactions.tx;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Duration;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.beans.factory.ObjectProvider;

import com.txrisk.config.EngineProperties;
import com.txrisk.domain.Decision;
import com.txrisk.domain.RuleConfig;
import com.txrisk.domain.Transaction;
import com.txrisk.engine.rules.AmountAnomalyRule;
import com.txrisk.engine.rules.DuplicateTransactionRule;
import com.txrisk.engine.rules.GeoMismatchRule;
import com.txrisk.engine.rules.HighRiskContextRule;
import com.txrisk.engine.rules.VelocityRule;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT) // rule-name stubs are shared with the @Nested suite
class RiskScoringEngineTest {

    @Mock
    private RuleConfigProvider configs;
    @Mock
    private FraudRule ruleA;
    @Mock
    private FraudRule ruleB;

    private RiskScoringEngine engine;
    private final Transaction transaction = tx().build();
    private final AccountContext ctx = AccountContext.empty("ACC-TEST-0001");

    @BeforeEach
    void setUp() {
        when(ruleA.name()).thenReturn("A");
        when(ruleB.name()).thenReturn("B");
        engine = new RiskScoringEngine(List.of(ruleA, ruleB), configs, newStateStore());
    }

    private void configure(String name, boolean enabled, int weight) {
        when(configs.get(name)).thenReturn(RuleConfig.of(name, enabled, weight, Map.of()).snapshot());
    }

    private void fires(FraudRule rule, String name, double severity) {
        when(rule.evaluate(any(), any(), any())).thenReturn(RuleResult.hit(name, severity, name + " fired", Map.of()));
    }

    private void passes(FraudRule rule, String name) {
        when(rule.evaluate(any(), any(), any())).thenReturn(RuleResult.pass(name, "ok", Map.of()));
    }

    @Test
    @DisplayName("weighted severities are summed: 60*0.5 + 25*1.0 = 55 -> REVIEW")
    void aggregatesWeightedScores() {
        configure("A", true, 60);
        configure("B", true, 25);
        fires(ruleA, "A", 0.5);
        fires(ruleB, "B", 1.0);

        ScoringResult result = engine.evaluate(transaction, ctx);

        assertThat(result.score()).isEqualTo(55);
        assertThat(result.decision()).isEqualTo(Decision.REVIEW);
        assertThat(result.results()).extracting(RuleResult::score).containsExactly(30, 25);
        assertThat(result.triggeredRulesCsv()).isEqualTo("A,B");
    }

    @Test
    @DisplayName("the total is clamped to 100")
    void clampsToHundred() {
        configure("A", true, 80);
        configure("B", true, 80);
        fires(ruleA, "A", 1.0);
        fires(ruleB, "B", 1.0);

        ScoringResult result = engine.evaluate(transaction, ctx);

        assertThat(result.score()).isEqualTo(100);
        assertThat(result.decision()).isEqualTo(Decision.BLOCK);
    }

    @Test
    @DisplayName("no rule firing -> score 0, APPROVE")
    void nothingFires() {
        configure("A", true, 80);
        configure("B", true, 80);
        passes(ruleA, "A");
        passes(ruleB, "B");

        ScoringResult result = engine.evaluate(transaction, ctx);

        assertThat(result.score()).isZero();
        assertThat(result.decision()).isEqualTo(Decision.APPROVE);
        assertThat(result.triggeredRules()).isEmpty();
    }

    @ParameterizedTest(name = "weight {0} -> {1}")
    @CsvSource({"0,APPROVE", "39,APPROVE", "40,REVIEW", "69,REVIEW", "70,BLOCK", "100,BLOCK"})
    @DisplayName("decision bands: 0-39 APPROVE, 40-69 REVIEW, 70-100 BLOCK")
    void decisionThresholds(int weight, Decision expected) {
        configure("A", true, weight);
        configure("B", false, 0);
        fires(ruleA, "A", 1.0);

        assertThat(engine.evaluate(transaction, ctx).decision()).isEqualTo(expected);
        assertThat(Decision.fromScore(weight)).isEqualTo(expected);
    }

    @Test
    @DisplayName("disabled rules are skipped entirely and reported as disabled")
    void disabledRuleIsSkipped() {
        configure("A", false, 90);
        configure("B", true, 30);
        fires(ruleB, "B", 1.0);

        ScoringResult result = engine.evaluate(transaction, ctx);

        verify(ruleA, never()).evaluate(any(), any(), any());
        assertThat(result.score()).isEqualTo(30);
        assertThat(result.results().get(0).enabled()).isFalse();
        assertThat(result.results().get(0).explanation()).isEqualTo("Rule disabled");
    }

    @Test
    @DisplayName("a rule without configuration is treated as disabled")
    void missingConfig() {
        when(configs.get("A")).thenReturn(null);
        configure("B", true, 50);
        fires(ruleB, "B", 1.0);

        ScoringResult result = engine.evaluate(transaction, ctx);

        verify(ruleA, never()).evaluate(any(), any(), any());
        assertThat(result.score()).isEqualTo(50);
    }

    @Test
    @DisplayName("a failing rule contributes 0 and never breaks scoring")
    void failingRuleIsIsolated() {
        configure("A", true, 90);
        configure("B", true, 45);
        when(ruleA.evaluate(any(), any(), any())).thenThrow(new IllegalStateException("boom"));
        fires(ruleB, "B", 1.0);

        ScoringResult result = engine.evaluate(transaction, ctx);

        assertThat(result.score()).isEqualTo(45);
        assertThat(result.results().get(0).explanation()).contains("IllegalStateException");
    }

    @Test
    @DisplayName("zero weight neutralises a rule without disabling it")
    void zeroWeight() {
        configure("A", true, 0);
        configure("B", true, 0);
        fires(ruleA, "A", 1.0);
        fires(ruleB, "B", 1.0);

        ScoringResult result = engine.evaluate(transaction, ctx);

        assertThat(result.score()).isZero();
        assertThat(result.triggeredRules()).containsExactly("A", "B");
    }

    static AccountStateStore newStateStore() {
        @SuppressWarnings("unchecked")
        ObjectProvider<AccountHistoryLoader> loader = mock(ObjectProvider.class);
        EngineProperties properties = new EngineProperties(1, List.of(),
                new EngineProperties.State(10_000, Duration.ofHours(1), 10_000, 50, Duration.ofMinutes(30)),
                new EngineProperties.Benchmark(1000, 10_000, 500, 100, 0.04, 10, 40_000, 80));
        return new AccountStateStore(properties, loader);
    }

    /** End-to-end through the real rules and the Caffeine-backed sliding-window state. */
    @Nested
    class WithRealRulesAndState {

        private RiskScoringEngine real;

        @BeforeEach
        void setUp() {
            List<FraudRule> rules = List.of(new VelocityRule(), new AmountAnomalyRule(),
                    new DuplicateTransactionRule(), new GeoMismatchRule(), new HighRiskContextRule());
            Map<String, RuleConfig> snapshots = new java.util.HashMap<>();
            rules.forEach(r -> snapshots.put(r.name(), TestTransactions.config(r)));
            real = new RiskScoringEngine(rules, snapshots::get, newStateStore());
        }

        @Test
        @DisplayName("state accumulates: the 6th transaction inside 60s trips the velocity rule")
        void velocityThroughState() {
            ScoringResult last = null;
            for (int i = 0; i < 6; i++) {
                last = real.score(tx().account("ACC-VEL").merchant("M-" + i).amount(10 + i)
                        .at(NOON.plusSeconds(i * 5L)).build(), false);
                if (i < 5) {
                    assertThat(last.triggeredRules()).doesNotContain(VelocityRule.NAME);
                }
            }
            assertThat(last.triggeredRules()).containsExactly(VelocityRule.NAME);
            assertThat(last.decision()).isEqualTo(Decision.REVIEW);
        }

        @Test
        @DisplayName("duplicate fingerprints are matched across calls")
        void duplicateThroughState() {
            real.score(tx().account("ACC-DUP").amount(42.42).at(NOON).build(), false);
            ScoringResult second = real.score(tx().account("ACC-DUP").amount(42.42).at(NOON.plusSeconds(30)).build(),
                    false);
            assertThat(second.triggeredRules()).containsExactly(DuplicateTransactionRule.NAME);
        }

        @Test
        @DisplayName("blocked transactions do not move the trusted location baseline")
        void blockedTransactionDoesNotPoisonBaseline() {
            real.score(tx().account("ACC-GEO").at(NOON).build(), false); // home: New York
            ScoringResult jump = real.score(tx().account("ACC-GEO").location(51.5074, -0.1278, "GB")
                    .at(NOON.plusSeconds(600)).build(), false);
            assertThat(jump.decision()).isEqualTo(Decision.BLOCK);

            // Back home 2 hours later: compared with New York (trusted), not with the blocked London charge.
            ScoringResult home = real.score(tx().account("ACC-GEO").merchant("M-2").amount(55)
                    .at(NOON.plusSeconds(7200)).build(), false);
            assertThat(home.triggeredRules()).doesNotContain(GeoMismatchRule.NAME);
            assertThat(home.decision()).isEqualTo(Decision.APPROVE);
        }

        @Test
        @DisplayName("accounts are isolated from each other")
        void accountsIsolated() {
            for (int i = 0; i < 6; i++) {
                real.score(tx().account("ACC-X-" + i).merchant("M-" + i).at(NOON).build(), false);
            }
            ScoringResult result = real.score(tx().account("ACC-X-99").at(NOON).build(), false);
            assertThat(result.decision()).isEqualTo(Decision.APPROVE);
        }
    }
}

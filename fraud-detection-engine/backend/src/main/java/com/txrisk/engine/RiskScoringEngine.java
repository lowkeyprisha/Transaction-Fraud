package com.txrisk.engine;

import java.util.ArrayList;
import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import com.txrisk.domain.Decision;
import com.txrisk.domain.RuleConfig;
import com.txrisk.domain.Transaction;

/**
 * Orchestrates the pluggable {@link FraudRule} strategies. Each enabled rule returns a severity in
 * [0, 1]; the engine multiplies it by the rule's live weight, sums the contributions and clamps the
 * total to [0, 100]. Decision bands: 0-39 APPROVE, 40-69 REVIEW, 70-100 BLOCK.
 */
@Component
public class RiskScoringEngine {

    private static final Logger log = LoggerFactory.getLogger(RiskScoringEngine.class);

    private final List<FraudRule> rules;
    private final RuleConfigProvider configProvider;
    private final AccountStateStore stateStore;

    public RiskScoringEngine(List<FraudRule> rules, RuleConfigProvider configProvider, AccountStateStore stateStore) {
        this.rules = List.copyOf(rules);
        this.configProvider = configProvider;
        this.stateStore = stateStore;
    }

    /**
     * Scores a transaction against the account's live sliding-window state and records it.
     *
     * @param hydrate re-load evicted account state from MySQL (real-time API path); the batch
     *                benchmark creates fresh accounts and skips the lookup.
     */
    public ScoringResult score(Transaction tx, boolean hydrate) {
        return stateStore.scoreWithState(tx, hydrate, ctx -> evaluate(tx, ctx));
    }

    /** Pure evaluation of all rules against a given context; does not touch account state. */
    public ScoringResult evaluate(Transaction tx, AccountContext ctx) {
        List<RuleResult> results = new ArrayList<>(rules.size());
        int total = 0;
        for (FraudRule rule : rules) {
            RuleConfig config = configProvider.get(rule.name());
            if (config == null || !config.isEnabled()) {
                results.add(RuleResult.disabled(rule.name()));
                continue;
            }
            RuleResult result;
            try {
                result = rule.evaluate(tx, ctx, config);
            } catch (RuntimeException e) {
                log.error("Rule {} failed for transaction {}", rule.name(), tx.getId(), e);
                result = RuleResult.error(rule.name(), e.getClass().getSimpleName());
            }
            int contribution = result.triggered()
                    ? (int) Math.round(Math.max(0, config.getWeight()) * result.severity())
                    : 0;
            total += contribution;
            results.add(result.withScore(contribution));
        }
        int score = Math.max(0, Math.min(100, total));
        return new ScoringResult(score, Decision.fromScore(score), results);
    }

    public List<FraudRule> rules() {
        return rules;
    }
}

package com.txrisk.engine;

import java.util.List;
import java.util.stream.Collectors;

import com.txrisk.domain.Decision;

public record ScoringResult(int score, Decision decision, List<RuleResult> results) {

    /** Comma-separated names of the rules that fired, as stored in {@code transactions.triggered_rules}. */
    public String triggeredRulesCsv() {
        return results.stream().filter(RuleResult::triggered).map(RuleResult::rule)
                .collect(Collectors.joining(","));
    }

    public List<String> triggeredRules() {
        return results.stream().filter(RuleResult::triggered).map(RuleResult::rule).toList();
    }
}

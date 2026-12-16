package com.txrisk.engine;

import java.util.Map;

import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * Outcome of one rule for one transaction.
 *
 * @param severity    0..1 strength reported by the rule
 * @param score       weighted contribution to the final 0..100 risk score (set by the engine)
 * @param explanation human-readable reason, shown to analysts and stored in the audit ledger
 * @param details     machine-readable evidence (e.g. distanceKm, speedKmh, zScore)
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record RuleResult(
        String rule,
        boolean enabled,
        boolean triggered,
        double severity,
        int score,
        String explanation,
        Map<String, Object> details) {

    public RuleResult {
        details = details == null ? Map.of() : details;
    }

    public static RuleResult pass(String rule, String explanation, Map<String, Object> details) {
        return new RuleResult(rule, true, false, 0.0, 0, explanation, details);
    }

    public static RuleResult hit(String rule, double severity, String explanation, Map<String, Object> details) {
        double clamped = Math.max(0.0, Math.min(1.0, severity));
        return new RuleResult(rule, true, true, Math.round(clamped * 1000.0) / 1000.0, 0, explanation, details);
    }

    public static RuleResult disabled(String rule) {
        return new RuleResult(rule, false, false, 0.0, 0, "Rule disabled", Map.of());
    }

    public static RuleResult error(String rule, String message) {
        return new RuleResult(rule, true, false, 0.0, 0, "Rule evaluation failed: " + message, Map.of());
    }

    public RuleResult withScore(int weightedScore) {
        return new RuleResult(rule, enabled, triggered, severity, weightedScore, explanation, details);
    }
}

package com.txrisk.engine.rules;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

import com.txrisk.domain.RuleConfig;
import com.txrisk.domain.Transaction;
import com.txrisk.engine.AccountContext;
import com.txrisk.engine.FraudRule;
import com.txrisk.engine.RuleResult;

/**
 * Compares the amount with the account's rolling baseline (last 50 trusted transactions).
 *
 * <ul>
 *   <li>amount >= {@code multiplier} x rolling mean: strong signal, severity 0.6 rising to 1.0;</li>
 *   <li>amount >= {@code hardLimit}: strong signal regardless of history (severity 0.85);</li>
 *   <li>both at once: severity 1.0;</li>
 *   <li>z-score > {@code zScoreThreshold} alone: soft signal (severity 0.35). On its own it stays
 *       below the REVIEW band and only escalates in combination with another rule.</li>
 * </ul>
 */
@Component
@Order(20)
public class AmountAnomalyRule implements FraudRule {

    public static final String NAME = "AMOUNT_ANOMALY";

    @Override
    public String name() {
        return NAME;
    }

    @Override
    public String displayName() {
        return "Amount Anomaly";
    }

    @Override
    public String description() {
        return "Flags amounts far above the account's rolling mean (K x mean or z-score) or above a hard high-value limit.";
    }

    @Override
    public int defaultWeight() {
        return 70;
    }

    @Override
    public Map<String, Object> defaultThresholds() {
        Map<String, Object> t = new LinkedHashMap<>();
        t.put("multiplier", 5.0);
        t.put("zScoreThreshold", 3.0);
        t.put("hardLimit", 10000);
        t.put("minHistory", 5);
        return t;
    }

    @Override
    public RuleResult evaluate(Transaction tx, AccountContext ctx, RuleConfig config) {
        double multiplier = config.threshold("multiplier", 5.0);
        double zThreshold = config.threshold("zScoreThreshold", 3.0);
        double hardLimit = config.threshold("hardLimit", 10_000);
        int minHistory = (int) config.threshold("minHistory", 5);

        double amount = tx.getAmount().doubleValue();
        double mean = ctx.rollingMean();
        double std = ctx.rollingStdDev();
        boolean enoughHistory = ctx.historySize() >= minHistory && mean > 0;
        double ratio = enoughHistory ? amount / mean : 0.0;
        double zScore = enoughHistory && std > 1e-9 ? (amount - mean) / std : 0.0;

        double severity = 0.0;
        List<String> reasons = new ArrayList<>(3);
        boolean overHardLimit = amount >= hardLimit;
        boolean overMultiplier = enoughHistory && ratio >= multiplier;

        if (overHardLimit) {
            severity = Math.max(severity, 0.85);
            reasons.add(Details.money(amount, tx.getCurrency()) + " exceeds the high-value limit of " + Details.money(hardLimit, tx.getCurrency()));
        }
        if (overMultiplier) {
            severity = Math.max(severity, Math.min(1.0, 0.6 + 0.05 * (ratio - multiplier)));
            reasons.add(String.format(java.util.Locale.US, "%.1fx the rolling mean of %s (limit %.1fx)",
                    ratio, Details.money(mean, tx.getCurrency()), multiplier));
        }
        if (overHardLimit && overMultiplier) {
            severity = 1.0;
        }
        if (enoughHistory && zScore > zThreshold) {
            severity = Math.max(severity, 0.35);
            reasons.add(String.format(java.util.Locale.US, "z-score %.1f > %.1f", zScore, zThreshold));
        }

        Map<String, Object> details = Details.of(
                "amount", amount,
                "rollingMean", mean,
                "rollingStdDev", std,
                "ratio", ratio,
                "zScore", zScore,
                "historySize", ctx.historySize(),
                "hardLimit", hardLimit);

        if (severity <= 0.0) {
            String text = enoughHistory
                    ? String.format(java.util.Locale.US, "%s is %.1fx the rolling mean of %s",
                    Details.money(amount, tx.getCurrency()), ratio, Details.money(mean, tx.getCurrency()))
                    : "Insufficient history (" + ctx.historySize() + "/" + minHistory + ") and below the hard limit";
            return RuleResult.pass(NAME, text, details);
        }
        return RuleResult.hit(NAME, severity, "Amount anomaly: " + String.join("; ", reasons), details);
    }
}

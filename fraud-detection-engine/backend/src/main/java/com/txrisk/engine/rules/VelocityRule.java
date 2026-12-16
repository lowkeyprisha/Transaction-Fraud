package com.txrisk.engine.rules;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;

import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

import com.txrisk.domain.RuleConfig;
import com.txrisk.domain.Transaction;
import com.txrisk.engine.AccountContext;
import com.txrisk.engine.FraudRule;
import com.txrisk.engine.RuleResult;

/**
 * Flags an account that exceeds {@code maxTransactions} within a sliding {@code windowSeconds}
 * window (the current transaction included), the classic card-testing / bot burst signature.
 */
@Component
@Order(10)
public class VelocityRule implements FraudRule {

    public static final String NAME = "VELOCITY";

    @Override
    public String name() {
        return NAME;
    }

    @Override
    public String displayName() {
        return "Velocity Burst";
    }

    @Override
    public String description() {
        return "Flags accounts exceeding N transactions within a sliding time window (card testing, bot bursts).";
    }

    @Override
    public int defaultWeight() {
        return 55;
    }

    @Override
    public Map<String, Object> defaultThresholds() {
        Map<String, Object> t = new LinkedHashMap<>();
        t.put("maxTransactions", 5);
        t.put("windowSeconds", 60);
        return t;
    }

    @Override
    public RuleResult evaluate(Transaction tx, AccountContext ctx, RuleConfig config) {
        int maxTransactions = (int) config.threshold("maxTransactions", 5);
        long windowSeconds = (long) config.threshold("windowSeconds", 60);
        Instant now = tx.getCreatedAt();
        int count = ctx.countBetween(now.minusSeconds(windowSeconds), now) + 1; // include current

        Map<String, Object> details = Details.of(
                "transactionsInWindow", count,
                "windowSeconds", windowSeconds,
                "maxTransactions", maxTransactions);

        if (count <= maxTransactions) {
            return RuleResult.pass(NAME,
                    count + " transaction(s) in the last " + windowSeconds + "s (limit " + maxTransactions + ")",
                    details);
        }
        int excess = count - maxTransactions;
        double severity = Math.min(1.0, 0.75 + 0.05 * (excess - 1));
        return RuleResult.hit(NAME, severity,
                "Velocity burst: " + count + " transactions in " + windowSeconds + "s exceeds the limit of "
                        + maxTransactions,
                details);
    }
}

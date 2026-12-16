package com.txrisk.engine.rules;

import java.time.Duration;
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

/** Flags an identical (account, merchant, amount) charge repeated within {@code windowSeconds}. */
@Component
@Order(30)
public class DuplicateTransactionRule implements FraudRule {

    public static final String NAME = "DUPLICATE";

    @Override
    public String name() {
        return NAME;
    }

    @Override
    public String displayName() {
        return "Duplicate Transaction";
    }

    @Override
    public String description() {
        return "Flags identical account + merchant + amount charges repeated within a short window (double swipes, replays).";
    }

    @Override
    public int defaultWeight() {
        return 45;
    }

    @Override
    public Map<String, Object> defaultThresholds() {
        Map<String, Object> t = new LinkedHashMap<>();
        t.put("windowSeconds", 120);
        return t;
    }

    @Override
    public RuleResult evaluate(Transaction tx, AccountContext ctx, RuleConfig config) {
        long windowSeconds = (long) config.threshold("windowSeconds", 120);
        Instant previous = ctx.lastIdenticalAt();
        String amount = Details.money(tx.getAmount().doubleValue(), tx.getCurrency());
        if (previous == null) {
            return RuleResult.pass(NAME, "No identical charge seen recently",
                    Details.of("windowSeconds", windowSeconds));
        }
        double secondsApart = Math.abs(Duration.between(previous, tx.getCreatedAt()).toMillis()) / 1000.0;
        Map<String, Object> details = Details.of(
                "secondsSinceIdentical", secondsApart,
                "windowSeconds", windowSeconds,
                "merchantId", tx.getMerchantId(),
                "amount", tx.getAmount().doubleValue());
        if (secondsApart > windowSeconds) {
            return RuleResult.pass(NAME, String.format(java.util.Locale.US,
                    "Last identical charge was %.0fs ago (window %ds)", secondsApart, windowSeconds), details);
        }
        return RuleResult.hit(NAME, 1.0, String.format(java.util.Locale.US,
                "Duplicate charge: %s at %s repeated after %.1fs (window %ds)",
                amount, tx.getMerchantId(), secondsApart, windowSeconds), details);
    }
}

package com.txrisk.engine.rules;

import java.time.ZoneOffset;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

import com.txrisk.domain.RuleConfig;
import com.txrisk.domain.Transaction;
import com.txrisk.engine.AccountContext;
import com.txrisk.engine.FraudRule;
import com.txrisk.engine.RuleResult;

/**
 * Contextual risk: high-risk merchant categories and high-value purchases during local night hours.
 * Local time is approximated from the transaction longitude (15 degrees = 1 hour), which needs no
 * time-zone database and is accurate enough for a night-time heuristic.
 * Severities: high-risk MCC 0.5, night-time high value 0.7, both 1.0.
 */
@Component
@Order(50)
public class HighRiskContextRule implements FraudRule {

    public static final String NAME = "HIGH_RISK_CONTEXT";

    private volatile CachedCategories cachedCategories = new CachedCategories("", Set.of());

    private record CachedCategories(String raw, Set<String> parsed) {
    }

    @Override
    public String name() {
        return NAME;
    }

    @Override
    public String displayName() {
        return "High-Risk Context";
    }

    @Override
    public String description() {
        return "Flags high-risk merchant categories (crypto, wires, gambling) and high-value purchases at local night time.";
    }

    @Override
    public int defaultWeight() {
        return 40;
    }

    @Override
    public Map<String, Object> defaultThresholds() {
        Map<String, Object> t = new LinkedHashMap<>();
        t.put("highRiskCategories", "CRYPTO_EXCHANGE,WIRE_TRANSFER,GAMBLING");
        t.put("nightStartHour", 0);
        t.put("nightEndHour", 5);
        t.put("nightAmountThreshold", 1000);
        return t;
    }

    @Override
    public RuleResult evaluate(Transaction tx, AccountContext ctx, RuleConfig config) {
        Set<String> categories = categories(config.thresholdText("highRiskCategories", ""));
        int nightStart = (int) config.threshold("nightStartHour", 0);
        int nightEnd = (int) config.threshold("nightEndHour", 5);
        double nightAmount = config.threshold("nightAmountThreshold", 1000);

        int localHour = localHour(tx);
        double amount = tx.getAmount().doubleValue();
        boolean highRiskMcc = categories.contains(tx.getMerchantCategory().toUpperCase(Locale.ROOT));
        boolean night = isNight(localHour, nightStart, nightEnd);
        boolean nightHighValue = night && amount >= nightAmount;

        Map<String, Object> details = Details.of(
                "merchantCategory", tx.getMerchantCategory(),
                "highRiskCategory", highRiskMcc,
                "localHour", localHour,
                "nightWindow", String.format(Locale.US, "%02d:00-%02d:00", nightStart, nightEnd),
                "nightAmountThreshold", nightAmount);

        if (highRiskMcc && nightHighValue) {
            return RuleResult.hit(NAME, 1.0, String.format(Locale.US,
                    "High-risk category %s and %s at local %02d:00 (night high-value)",
                    tx.getMerchantCategory(), Details.money(amount, tx.getCurrency()), localHour), details);
        }
        if (nightHighValue) {
            return RuleResult.hit(NAME, 0.7, String.format(Locale.US,
                    "Night-time high-value purchase: %s at local %02d:00 (threshold %s)",
                    Details.money(amount, tx.getCurrency()), localHour, Details.money(nightAmount, tx.getCurrency())), details);
        }
        if (highRiskMcc) {
            return RuleResult.hit(NAME, 0.5, "High-risk merchant category " + tx.getMerchantCategory(), details);
        }
        return RuleResult.pass(NAME, String.format(Locale.US, "%s at local %02d:00 - no contextual risk",
                tx.getMerchantCategory(), localHour), details);
    }

    static int localHour(Transaction tx) {
        int utcHour = tx.getCreatedAt().atOffset(ZoneOffset.UTC).getHour();
        int offset = (int) Math.round(tx.getLongitude() / 15.0);
        return Math.floorMod(utcHour + offset, 24);
    }

    static boolean isNight(int hour, int start, int end) {
        if (start == end) {
            return false;
        }
        return start < end ? hour >= start && hour < end : hour >= start || hour < end;
    }

    private Set<String> categories(String raw) {
        CachedCategories cached = cachedCategories;
        if (!cached.raw().equals(raw)) {
            Set<String> parsed = Arrays.stream(raw.split(","))
                    .map(s -> s.trim().toUpperCase(Locale.ROOT))
                    .filter(s -> !s.isEmpty())
                    .collect(Collectors.toUnmodifiableSet());
            cached = new CachedCategories(raw, parsed);
            cachedCategories = cached;
        }
        return cached.parsed();
    }
}

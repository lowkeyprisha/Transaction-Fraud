package com.txrisk.engine.rules;

import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

import com.txrisk.common.GeoUtils;
import com.txrisk.domain.RuleConfig;
import com.txrisk.domain.Transaction;
import com.txrisk.engine.AccountContext;
import com.txrisk.engine.FraudRule;
import com.txrisk.engine.PreviousLocation;
import com.txrisk.engine.RuleResult;

/**
 * Computes the Haversine distance from the account's last trusted location. Implied speed above
 * {@code maxSpeedKmh} (faster than a commercial jet) is impossible travel (severity 1.0); a country
 * change within {@code countryChangeWindowMinutes} at a feasible speed is a softer signal (0.5).
 * Moves shorter than {@code minDistanceKm} are ignored to absorb GPS / IP-geolocation noise.
 */
@Component
@Order(40)
public class GeoMismatchRule implements FraudRule {

    public static final String NAME = "GEO_MISMATCH";

    @Override
    public String name() {
        return NAME;
    }

    @Override
    public String displayName() {
        return "Geo Mismatch / Impossible Travel";
    }

    @Override
    public String description() {
        return "Haversine distance vs. the previous trusted location: flags impossible travel speed or a sudden country change.";
    }

    @Override
    public int defaultWeight() {
        return 80;
    }

    @Override
    public Map<String, Object> defaultThresholds() {
        Map<String, Object> t = new LinkedHashMap<>();
        t.put("maxSpeedKmh", 900);
        t.put("minDistanceKm", 100);
        t.put("countryChangeWindowMinutes", 60);
        return t;
    }

    @Override
    public RuleResult evaluate(Transaction tx, AccountContext ctx, RuleConfig config) {
        double maxSpeed = config.threshold("maxSpeedKmh", 900);
        double minDistance = config.threshold("minDistanceKm", 100);
        double countryWindowMinutes = config.threshold("countryChangeWindowMinutes", 60);

        PreviousLocation prev = ctx.previousLocation();
        if (prev == null) {
            return RuleResult.pass(NAME, "First observed location for this account",
                    Details.of("toLat", tx.getLatitude(), "toLon", tx.getLongitude(),
                            "toCountry", tx.getCountryCode()));
        }
        double distanceKm = GeoUtils.haversineKm(prev.latitude(), prev.longitude(), tx.getLatitude(),
                tx.getLongitude());
        double elapsedSeconds = Math.abs(Duration.between(prev.at(), tx.getCreatedAt()).toMillis()) / 1000.0;
        double speedKmh = distanceKm / (Math.max(elapsedSeconds, 1.0) / 3600.0);
        double elapsedMinutes = elapsedSeconds / 60.0;
        boolean countryChanged = !prev.countryCode().equalsIgnoreCase(tx.getCountryCode());

        Map<String, Object> details = Details.of(
                "distanceKm", distanceKm,
                "elapsedMinutes", elapsedMinutes,
                "speedKmh", speedKmh,
                "maxSpeedKmh", maxSpeed,
                "fromCountry", prev.countryCode(),
                "toCountry", tx.getCountryCode(),
                "fromLat", prev.latitude(),
                "fromLon", prev.longitude(),
                "toLat", tx.getLatitude(),
                "toLon", tx.getLongitude());

        if (distanceKm >= minDistance && speedKmh > maxSpeed) {
            return RuleResult.hit(NAME, 1.0, String.format(Locale.US,
                    "Impossible travel: %,.0f km from %s to %s in %s (%,.0f km/h > %,.0f km/h)",
                    distanceKm, prev.countryCode(), tx.getCountryCode(), humanDuration(elapsedSeconds),
                    speedKmh, maxSpeed), details);
        }
        if (countryChanged && elapsedMinutes <= countryWindowMinutes) {
            return RuleResult.hit(NAME, 0.5, String.format(Locale.US,
                    "Country changed %s -> %s within %s (window %.0f min)",
                    prev.countryCode(), tx.getCountryCode(), humanDuration(elapsedSeconds), countryWindowMinutes),
                    details);
        }
        return RuleResult.pass(NAME, String.format(Locale.US, "%,.1f km from previous location in %s (%,.0f km/h)",
                distanceKm, humanDuration(elapsedSeconds), speedKmh), details);
    }

    static String humanDuration(double seconds) {
        if (seconds < 90) {
            return String.format(Locale.US, "%.0fs", seconds);
        }
        if (seconds < 5400) {
            return String.format(Locale.US, "%.0f min", seconds / 60);
        }
        return String.format(Locale.US, "%.1f h", seconds / 3600);
    }
}

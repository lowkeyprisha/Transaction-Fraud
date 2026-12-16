package com.txrisk.engine.rules;

import static com.txrisk.engine.TestTransactions.NOON;
import static com.txrisk.engine.TestTransactions.config;
import static com.txrisk.engine.TestTransactions.tx;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import java.time.Instant;
import java.util.Map;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import com.txrisk.common.GeoUtils;
import com.txrisk.engine.AccountContext;
import com.txrisk.engine.RuleResult;

class GeoMismatchRuleTest {

    private static final double NYC_LAT = 40.7128;
    private static final double NYC_LON = -74.0060;
    private static final double LON_LAT = 51.5074;
    private static final double LON_LON = -0.1278;

    private final GeoMismatchRule rule = new GeoMismatchRule();

    private static AccountContext lastSeen(Instant at, double lat, double lon, String country) {
        return AccountContext.builder("ACC-TEST-0001").previousLocation(at, lat, lon, country).build();
    }

    @Test
    @DisplayName("haversine: New York to London is ~5,570 km")
    void haversineDistance() {
        assertThat(GeoUtils.haversineKm(NYC_LAT, NYC_LON, LON_LAT, LON_LON)).isCloseTo(5_570, within(10.0));
        assertThat(GeoUtils.haversineKm(NYC_LAT, NYC_LON, NYC_LAT, NYC_LON)).isZero();
    }

    @Test
    @DisplayName("normal: first transaction of an account has nothing to compare against")
    void noPreviousLocation() {
        RuleResult result = rule.evaluate(tx().build(), AccountContext.empty("A"), config(rule));
        assertThat(result.triggered()).isFalse();
        assertThat(result.explanation()).contains("First observed location");
    }

    @Test
    @DisplayName("normal: local movement within the same city passes")
    void localMovementPasses() {
        AccountContext ctx = lastSeen(NOON.minusSeconds(600), 40.73, -73.99, "US");
        RuleResult result = rule.evaluate(tx().build(), ctx, config(rule));
        assertThat(result.triggered()).isFalse();
    }

    @Test
    @DisplayName("fraud: New York -> London in 30 minutes is impossible travel")
    void impossibleTravel() {
        AccountContext ctx = lastSeen(NOON.minusSeconds(1800), NYC_LAT, NYC_LON, "US");
        RuleResult result = rule.evaluate(tx().location(LON_LAT, LON_LON, "GB").build(), ctx, config(rule));
        assertThat(result.triggered()).isTrue();
        assertThat(result.severity()).isEqualTo(1.0);
        assertThat((double) result.details().get("speedKmh")).isGreaterThan(10_000);
        assertThat(result.explanation()).startsWith("Impossible travel").contains("US to GB");
    }

    @Test
    @DisplayName("normal: New York -> London 8 hours later is a feasible flight")
    void feasibleLongHaulFlight() {
        AccountContext ctx = lastSeen(NOON.minusSeconds(8 * 3600), NYC_LAT, NYC_LON, "US");
        RuleResult result = rule.evaluate(tx().location(LON_LAT, LON_LON, "GB").build(), ctx, config(rule));
        assertThat(result.triggered()).isFalse();
    }

    @Test
    @DisplayName("boundary: implied speed exactly at the limit passes, just above it triggers")
    void speedBoundary() {
        // New York -> Boston
        double distance = GeoUtils.haversineKm(NYC_LAT, NYC_LON, 42.3601, -71.0589);
        long secondsAtLimit = Math.round(distance / 900.0 * 3600.0) + 1; // slightly slower than 900 km/h
        RuleResult atLimit = rule.evaluate(tx().location(42.3601, -71.0589, "US").build(),
                lastSeen(NOON.minusSeconds(secondsAtLimit), NYC_LAT, NYC_LON, "US"), config(rule));
        assertThat(atLimit.triggered()).isFalse();

        RuleResult tooFast = rule.evaluate(tx().location(42.3601, -71.0589, "US").build(),
                lastSeen(NOON.minusSeconds(secondsAtLimit - 30), NYC_LAT, NYC_LON, "US"), config(rule));
        assertThat(tooFast.triggered()).isTrue();
    }

    @Test
    @DisplayName("boundary: jumps shorter than minDistanceKm are treated as geolocation noise")
    void shortJumpIgnoredEvenIfFast() {
        // ~60 km in 10 seconds is "fast", but below the 100 km noise floor
        AccountContext ctx = lastSeen(NOON.minusSeconds(10), NYC_LAT, NYC_LON, "US");
        RuleResult result = rule.evaluate(tx().location(41.25, -74.0060, "US").build(), ctx, config(rule));
        assertThat(result.triggered()).isFalse();
    }

    @Test
    @DisplayName("fraud: a feasible but sudden country change is a softer signal (0.5)")
    void suddenCountryChange() {
        // Toronto -> Detroit, ~330 km in 45 minutes (440 km/h): feasible, but the country changed
        AccountContext ctx = lastSeen(NOON.minusSeconds(45 * 60), 43.6532, -79.3832, "CA");
        RuleResult result = rule.evaluate(tx().location(42.3314, -83.0458, "US").build(), ctx, config(rule));
        assertThat(result.triggered()).isTrue();
        assertThat(result.severity()).isEqualTo(0.5);
        assertThat(result.explanation()).contains("Country changed CA -> US");
    }

    @Test
    @DisplayName("normal: the same country change outside the window passes")
    void countryChangeOutsideWindow() {
        AccountContext ctx = lastSeen(NOON.minusSeconds(3 * 3600), 43.6532, -79.3832, "CA");
        RuleResult result = rule.evaluate(tx().location(42.3314, -83.0458, "US").build(), ctx, config(rule));
        assertThat(result.triggered()).isFalse();
    }

    @Test
    @DisplayName("boundary: simultaneous transactions far apart use a 1s floor instead of dividing by zero")
    void zeroElapsedTime() {
        AccountContext ctx = lastSeen(NOON, NYC_LAT, NYC_LON, "US");
        RuleResult result = rule.evaluate(tx().location(LON_LAT, LON_LON, "GB").build(), ctx, config(rule));
        assertThat(result.triggered()).isTrue();
        assertThat((double) result.details().get("speedKmh")).isFinite();
    }

    @Test
    @DisplayName("config: a higher speed limit tolerates faster travel")
    void configurableSpeed() {
        AccountContext ctx = lastSeen(NOON.minusSeconds(4 * 3600), NYC_LAT, NYC_LON, "US"); // ~1,390 km/h
        RuleResult strict = rule.evaluate(tx().location(LON_LAT, LON_LON, "GB").build(), ctx, config(rule));
        RuleResult relaxed = rule.evaluate(tx().location(LON_LAT, LON_LON, "GB").build(), ctx,
                config(rule, Map.of("maxSpeedKmh", 2000)));
        assertThat(strict.triggered()).isTrue();
        assertThat(relaxed.triggered()).isFalse();
    }
}

package com.txrisk.engine;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;

import com.txrisk.domain.RuleConfig;
import com.txrisk.domain.Transaction;

/** Test fixtures for building transactions and rule configs. */
public final class TestTransactions {

    private static final AtomicLong IDS = new AtomicLong(1_000);

    public static final Instant NOON = Instant.parse("2026-03-10T12:00:00Z");

    private TestTransactions() {
    }

    public static Builder tx() {
        return new Builder();
    }

    public static RuleConfig config(FraudRule rule) {
        return RuleConfig.of(rule.name(), true, rule.defaultWeight(), rule.defaultThresholds()).snapshot();
    }

    public static RuleConfig config(FraudRule rule, Map<String, Object> overrides) {
        Map<String, Object> thresholds = new java.util.LinkedHashMap<>(rule.defaultThresholds());
        thresholds.putAll(overrides);
        return RuleConfig.of(rule.name(), true, rule.defaultWeight(), thresholds).snapshot();
    }

    public static final class Builder {
        private String account = "ACC-TEST-0001";
        private String merchant = "M-00001";
        private String category = "GROCERY";
        private double amount = 50.00;
        private String currency = "USD";
        private double lat = 40.7128;
        private double lon = -74.0060;
        private String country = "US";
        private Instant at = NOON;

        public Builder account(String value) {
            this.account = value;
            return this;
        }

        public Builder merchant(String value) {
            this.merchant = value;
            return this;
        }

        public Builder category(String value) {
            this.category = value;
            return this;
        }

        public Builder amount(double value) {
            this.amount = value;
            return this;
        }

        public Builder currency(String value) {
            this.currency = value;
            return this;
        }

        public Builder location(double latitude, double longitude, String countryCode) {
            this.lat = latitude;
            this.lon = longitude;
            this.country = countryCode;
            return this;
        }

        public Builder at(Instant value) {
            this.at = value;
            return this;
        }

        public Transaction build() {
            return new Transaction(IDS.incrementAndGet(), account, merchant, category,
                    BigDecimal.valueOf(amount).setScale(2, java.math.RoundingMode.HALF_UP), currency, lat, lon, country,
                    "203.0.113.1", "dev-test", at);
        }
    }
}

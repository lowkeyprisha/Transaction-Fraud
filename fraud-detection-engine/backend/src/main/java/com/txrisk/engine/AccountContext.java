package com.txrisk.engine;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Immutable snapshot of an account's behavioural state, taken immediately before the current
 * transaction is scored. Built from the Caffeine-backed {@link AccountStateStore} on the hot path
 * and from the {@link Builder} in tests.
 */
public final class AccountContext {

    private final String accountId;
    private final long[] recentEventMillis; // prior transactions inside the look-back, ascending
    private final int historySize;
    private final double rollingMean;
    private final double rollingStdDev;
    private final PreviousLocation previousLocation;
    private final Instant lastIdenticalAt;

    private AccountContext(String accountId, long[] recentEventMillis, int historySize, double rollingMean,
                           double rollingStdDev, PreviousLocation previousLocation, Instant lastIdenticalAt) {
        this.accountId = accountId;
        this.recentEventMillis = recentEventMillis;
        this.historySize = historySize;
        this.rollingMean = rollingMean;
        this.rollingStdDev = rollingStdDev;
        this.previousLocation = previousLocation;
        this.lastIdenticalAt = lastIdenticalAt;
    }

    static AccountContext of(String accountId, long[] recentEventMillis, int historySize, double rollingMean,
                             double rollingStdDev, PreviousLocation previousLocation, Instant lastIdenticalAt) {
        return new AccountContext(accountId, recentEventMillis, historySize, rollingMean, rollingStdDev,
                previousLocation, lastIdenticalAt);
    }

    public static AccountContext empty(String accountId) {
        return new AccountContext(accountId, new long[0], 0, 0.0, 0.0, null, null);
    }

    public static Builder builder(String accountId) {
        return new Builder(accountId);
    }

    /** Number of prior transactions with timestamps in {@code [fromInclusive, toInclusive]}. */
    public int countBetween(Instant fromInclusive, Instant toInclusive) {
        long from = fromInclusive.toEpochMilli();
        long to = toInclusive.toEpochMilli();
        int count = 0;
        for (int i = recentEventMillis.length - 1; i >= 0; i--) {
            long t = recentEventMillis[i];
            if (t >= from && t <= to) {
                count++;
            }
        }
        return count;
    }

    public String accountId() {
        return accountId;
    }

    public int recentEventCount() {
        return recentEventMillis.length;
    }

    public int historySize() {
        return historySize;
    }

    public double rollingMean() {
        return rollingMean;
    }

    public double rollingStdDev() {
        return rollingStdDev;
    }

    public PreviousLocation previousLocation() {
        return previousLocation;
    }

    public Instant lastIdenticalAt() {
        return lastIdenticalAt;
    }

    public static final class Builder {
        private final String accountId;
        private final List<Instant> events = new ArrayList<>();
        private double[] amounts = new double[0];
        private PreviousLocation previousLocation;
        private Instant lastIdenticalAt;

        private Builder(String accountId) {
            this.accountId = accountId;
        }

        public Builder recentEvents(List<Instant> timestamps) {
            events.addAll(timestamps);
            return this;
        }

        public Builder amountHistory(double... history) {
            this.amounts = history.clone();
            return this;
        }

        public Builder previousLocation(Instant at, double lat, double lon, String country) {
            this.previousLocation = new PreviousLocation(at, lat, lon, country);
            return this;
        }

        public Builder lastIdenticalAt(Instant at) {
            this.lastIdenticalAt = at;
            return this;
        }

        public AccountContext build() {
            long[] millis = events.stream().mapToLong(Instant::toEpochMilli).sorted().toArray();
            double mean = Arrays.stream(amounts).average().orElse(0.0);
            double variance = amounts.length < 2 ? 0.0
                    : Arrays.stream(amounts).map(a -> (a - mean) * (a - mean)).sum() / (amounts.length - 1);
            return new AccountContext(accountId, millis, amounts.length, mean, Math.sqrt(variance),
                    previousLocation, lastIdenticalAt);
        }
    }
}

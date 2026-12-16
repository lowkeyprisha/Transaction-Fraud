package com.txrisk.engine;

import java.time.Instant;
import java.util.Arrays;

import com.txrisk.domain.Decision;
import com.txrisk.domain.Transaction;

/**
 * Mutable per-account sliding-window state held in Caffeine. All access is serialised by
 * {@link AccountStateStore} (it synchronises on the instance), so the fields need no extra guards.
 *
 * <ul>
 *   <li>recent event timestamps (ring buffer, pruned to the look-back) feed the velocity window;</li>
 *   <li>the last {@code historySize} non-blocked amounts feed rolling mean / standard deviation;</li>
 *   <li>the last non-blocked location feeds impossible-travel checks.</li>
 * </ul>
 * Blocked transactions still count towards velocity (attempts matter) but never move the trusted
 * amount baseline or trusted location, so an attacker cannot "teach" the model their behaviour.
 */
final class AccountState {

    private final double[] amounts;
    private int amountCount;
    private int amountHead;

    private long[] events = new long[16];
    private int eventStart;
    private int eventSize;

    private PreviousLocation lastLocation;

    AccountState(int historySize) {
        this.amounts = new double[historySize];
    }

    AccountContext snapshot(String accountId, Instant lastIdenticalAt) {
        long[] recent = new long[eventSize];
        for (int i = 0; i < eventSize; i++) {
            recent[i] = events[(eventStart + i) % events.length];
        }
        double mean = 0.0;
        double std = 0.0;
        if (amountCount > 0) {
            double sum = 0.0;
            for (int i = 0; i < amountCount; i++) {
                sum += amounts[i];
            }
            mean = sum / amountCount;
            if (amountCount > 1) {
                double sq = 0.0;
                for (int i = 0; i < amountCount; i++) {
                    double d = amounts[i] - mean;
                    sq += d * d;
                }
                std = Math.sqrt(sq / (amountCount - 1));
            }
        }
        return AccountContext.of(accountId, recent, amountCount, mean, std, lastLocation, lastIdenticalAt);
    }

    void record(Transaction tx, Decision decision, long maxLookbackMillis) {
        long at = tx.getCreatedAt().toEpochMilli();
        pruneEvents(at - maxLookbackMillis);
        appendEvent(at);
        if (decision != Decision.BLOCK) {
            amounts[amountHead] = tx.getAmount().doubleValue();
            amountHead = (amountHead + 1) % amounts.length;
            if (amountCount < amounts.length) {
                amountCount++;
            }
            if (lastLocation == null || !lastLocation.at().isAfter(tx.getCreatedAt())) {
                lastLocation = new PreviousLocation(tx.getCreatedAt(), tx.getLatitude(), tx.getLongitude(),
                        tx.getCountryCode());
            }
        }
    }

    private void pruneEvents(long oldestAllowed) {
        while (eventSize > 0 && events[eventStart] < oldestAllowed) {
            eventStart = (eventStart + 1) % events.length;
            eventSize--;
        }
    }

    private void appendEvent(long at) {
        if (eventSize == events.length) {
            long[] grown = new long[events.length * 2];
            for (int i = 0; i < eventSize; i++) {
                grown[i] = events[(eventStart + i) % events.length];
            }
            events = grown;
            eventStart = 0;
        }
        events[(eventStart + eventSize) % events.length] = at;
        eventSize++;
    }

    int eventCount() {
        return eventSize;
    }

    @Override
    public String toString() {
        return "AccountState{amounts=" + Arrays.toString(Arrays.copyOf(amounts, amountCount))
                + ", events=" + eventSize + ", lastLocation=" + lastLocation + '}';
    }
}

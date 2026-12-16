package com.txrisk.query;

import java.util.Arrays;

import org.springframework.stereotype.Component;

/** Rolling window of the most recent flagged-queue query timings, for live p95 telemetry. */
@Component
public class QueryLatencyRecorder {

    private static final int CAPACITY = 500;

    private final double[] samples = new double[CAPACITY];
    private int head;
    private int size;

    public synchronized void record(double millis) {
        samples[head] = millis;
        head = (head + 1) % CAPACITY;
        if (size < CAPACITY) {
            size++;
        }
    }

    public synchronized LatencyStats stats() {
        if (size == 0) {
            return new LatencyStats(0, 0, 0, 0, 0);
        }
        double[] copy = Arrays.copyOf(samples, size);
        Arrays.sort(copy);
        return new LatencyStats(size, percentile(copy, 50), percentile(copy, 95), percentile(copy, 99),
                copy[copy.length - 1]);
    }

    /** Nearest-rank percentile over an ascending array. */
    public static double percentile(double[] sortedAscending, double pct) {
        if (sortedAscending.length == 0) {
            return 0.0;
        }
        int rank = (int) Math.ceil(pct / 100.0 * sortedAscending.length);
        int index = Math.max(0, Math.min(sortedAscending.length - 1, rank - 1));
        return Math.round(sortedAscending[index] * 100.0) / 100.0;
    }

    public record LatencyStats(int samples, double p50Ms, double p95Ms, double p99Ms, double maxMs) {
    }
}

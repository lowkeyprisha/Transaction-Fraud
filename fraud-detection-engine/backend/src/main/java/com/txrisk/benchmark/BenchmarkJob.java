package com.txrisk.benchmark;

import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.atomic.AtomicInteger;

/** Mutable progress tracker of a running benchmark, polled by the UI. */
public final class BenchmarkJob {

    public enum Status { QUEUED, GENERATING, SCORING, MEASURING, COMPLETED, FAILED }

    private final String jobId;
    private final int requested;
    private final Instant createdAt = Instant.now();
    private final AtomicInteger scored = new AtomicInteger();
    private final AtomicInteger persisted = new AtomicInteger();
    private volatile Status status = Status.QUEUED;
    private volatile String phase = "Queued";
    private volatile long startNanos;
    private volatile Instant startedAt;
    private volatile Long ingestElapsedMs;
    private volatile Long finishedElapsedMs;
    private volatile BenchmarkReport report;
    private volatile String error;

    public BenchmarkJob(String jobId, int requested) {
        this.jobId = jobId;
        this.requested = requested;
    }

    void start() {
        startNanos = System.nanoTime();
        startedAt = Instant.now();
    }

    void phase(Status status, String phase) {
        this.status = status;
        this.phase = phase;
    }

    void ingestFinished() {
        ingestElapsedMs = elapsedMs();
    }

    void complete(BenchmarkReport report) {
        this.report = report;
        this.finishedElapsedMs = elapsedMs();
        phase(Status.COMPLETED, "Completed");
    }

    void fail(String message) {
        this.error = message;
        this.finishedElapsedMs = elapsedMs();
        phase(Status.FAILED, "Failed");
    }

    long elapsedMs() {
        return startNanos == 0 ? 0 : Duration.ofNanos(System.nanoTime() - startNanos).toMillis();
    }

    AtomicInteger scoredCounter() {
        return scored;
    }

    AtomicInteger persistedCounter() {
        return persisted;
    }

    public String jobId() {
        return jobId;
    }

    public Status status() {
        return status;
    }

    public boolean isActive() {
        return status != Status.COMPLETED && status != Status.FAILED;
    }

    public BenchmarkStatus snapshot() {
        long elapsed = finishedElapsedMs != null ? finishedElapsedMs : elapsedMs();
        long ingestMs = ingestElapsedMs != null ? ingestElapsedMs : elapsed;
        int done = persisted.get();
        double throughput = ingestMs <= 0 ? 0.0 : Math.round(done / (ingestMs / 1000.0) * 10.0) / 10.0;
        double progress = requested == 0 ? 0.0 : Math.round(done * 1000.0 / requested) / 10.0;
        return new BenchmarkStatus(jobId, status, phase, requested, scored.get(), done, progress, elapsed,
                throughput, createdAt, startedAt, report, error);
    }

    public record BenchmarkStatus(
            String jobId,
            Status status,
            String phase,
            int totalTransactions,
            int scored,
            int persisted,
            double progressPct,
            long elapsedMs,
            double throughputTxPerSec,
            Instant createdAt,
            Instant startedAt,
            BenchmarkReport report,
            String error) {
    }
}

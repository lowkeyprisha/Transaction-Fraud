package com.txrisk.domain;

import java.time.Instant;

import org.hibernate.annotations.Immutable;
import org.springframework.data.domain.Persistable;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.PostLoad;
import jakarta.persistence.PostPersist;
import jakarta.persistence.Table;
import jakarta.persistence.Transient;

/** Historical record of one completed benchmark run (powers the "Peak Throughput" KPI). */
@Entity
@Immutable
@Table(name = "benchmark_runs")
public class BenchmarkRun implements Persistable<Long> {

    @Id
    @Column(name = "id")
    private Long id;

    @Column(name = "job_id", nullable = false, length = 36)
    private String jobId;

    @Column(name = "started_at", nullable = false)
    private Instant startedAt;

    @Column(name = "completed_at", nullable = false)
    private Instant completedAt;

    @Column(name = "total_transactions", nullable = false)
    private int totalTransactions;

    @Column(name = "elapsed_ms", nullable = false)
    private long elapsedMs;

    @Column(name = "throughput_tx_per_sec", nullable = false)
    private double throughputTxPerSec;

    @Column(name = "flagged_count", nullable = false)
    private int flaggedCount;

    @Column(name = "p95_query_latency_ms", nullable = false)
    private double p95QueryLatencyMs;

    @Column(name = "sla_passed", nullable = false)
    private boolean slaPassed;

    @Column(name = "report_json", nullable = false, columnDefinition = "TEXT")
    private String reportJson;

    @Transient
    private boolean isNew = true;

    protected BenchmarkRun() {
    }

    public BenchmarkRun(long id, String jobId, Instant startedAt, Instant completedAt, int totalTransactions,
                        long elapsedMs, double throughputTxPerSec, int flaggedCount, double p95QueryLatencyMs,
                        boolean slaPassed, String reportJson) {
        this.id = id;
        this.jobId = jobId;
        this.startedAt = startedAt;
        this.completedAt = completedAt;
        this.totalTransactions = totalTransactions;
        this.elapsedMs = elapsedMs;
        this.throughputTxPerSec = throughputTxPerSec;
        this.flaggedCount = flaggedCount;
        this.p95QueryLatencyMs = p95QueryLatencyMs;
        this.slaPassed = slaPassed;
        this.reportJson = reportJson;
    }

    @PostLoad
    @PostPersist
    void markNotNew() {
        this.isNew = false;
    }

    @Override
    public Long getId() {
        return id;
    }

    @Override
    public boolean isNew() {
        return isNew;
    }

    public String getJobId() {
        return jobId;
    }

    public Instant getStartedAt() {
        return startedAt;
    }

    public Instant getCompletedAt() {
        return completedAt;
    }

    public int getTotalTransactions() {
        return totalTransactions;
    }

    public long getElapsedMs() {
        return elapsedMs;
    }

    public double getThroughputTxPerSec() {
        return throughputTxPerSec;
    }

    public int getFlaggedCount() {
        return flaggedCount;
    }

    public double getP95QueryLatencyMs() {
        return p95QueryLatencyMs;
    }

    public boolean isSlaPassed() {
        return slaPassed;
    }

    public String getReportJson() {
        return reportJson;
    }
}

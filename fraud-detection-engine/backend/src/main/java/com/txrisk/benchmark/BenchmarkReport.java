package com.txrisk.benchmark;

import java.time.Instant;
import java.util.List;
import java.util.Map;

/** Structured telemetry of one benchmark run. */
public record BenchmarkReport(
        String jobId,
        String runTag,
        int totalTransactions,
        int accountCount,
        int chunkSize,
        int jdbcBatchSize,
        long generationMs,
        long scoringMs,
        long persistenceMs,
        long elapsedMs,
        double throughputTxPerSec,
        int flaggedCount,
        int blockedCount,
        int reviewCount,
        int approvedCount,
        double flaggedRatePct,
        Map<String, Long> ruleHitCounts,
        Detection detection,
        Latency latency,
        double p95QueryLatencyMs,
        long auditEntriesWritten,
        long auditHeadSequence,
        String auditHeadHash,
        long totalRowsInTable,
        Sla sla,
        Instant startedAt,
        Instant completedAt) {

    public record Detection(
            Map<String, Integer> injectedScenarioTransactions,
            int expectedFraud,
            int truePositives,
            int falsePositives,
            int falseNegatives,
            double recallPct,
            double precisionPct,
            Map<String, ScenarioDetection> perScenario) {
    }

    public record ScenarioDetection(int attackTransactions, int detected, double detectionRatePct) {
    }

    public record Latency(
            int samples,
            int warmupQueries,
            double p50Ms,
            double p95Ms,
            double p99Ms,
            double maxMs,
            double meanMs,
            List<ProbeSample> probes) {
    }

    public record ProbeSample(String query, String accessPath, double ms, long rows) {
    }

    public record Sla(
            long elapsedTargetMs,
            boolean elapsedPassed,
            double p95TargetMs,
            boolean p95Passed) {

        public boolean allPassed() {
            return elapsedPassed && p95Passed;
        }
    }
}

package com.txrisk.service;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import org.springframework.cache.annotation.Cacheable;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.txrisk.audit.AuditChainService;
import com.txrisk.domain.BenchmarkRun;
import com.txrisk.domain.Decision;
import com.txrisk.engine.AccountStateStore;
import com.txrisk.engine.FraudRule;
import com.txrisk.engine.RiskScoringEngine;
import com.txrisk.query.FlaggedFilter;
import com.txrisk.query.QueryLatencyRecorder;
import com.txrisk.query.TransactionQueryRepository;
import com.txrisk.query.TransactionSummary;
import com.txrisk.repository.BenchmarkRunRepository;

/**
 * Dashboard aggregates, read from the incrementally maintained {@code stats_hourly} and
 * {@code stats_rule_hits} rollups (a few hundred rows, regardless of how many transactions exist).
 * Results are additionally cached for 5 seconds (Caffeine) and evicted after every benchmark run.
 */
@Service
public class AnalyticsService {

    private final JdbcTemplate jdbc;
    private final TransactionQueryRepository queryRepository;
    private final BenchmarkRunRepository benchmarkRuns;
    private final QueryLatencyRecorder latencyRecorder;
    private final AccountStateStore stateStore;
    private final AuditChainService auditChain;
    private final RiskScoringEngine engine;
    private final RuleConfigService ruleConfigService;

    public AnalyticsService(JdbcTemplate jdbc, TransactionQueryRepository queryRepository,
                            BenchmarkRunRepository benchmarkRuns, QueryLatencyRecorder latencyRecorder,
                            AccountStateStore stateStore, AuditChainService auditChain, RiskScoringEngine engine,
                            RuleConfigService ruleConfigService) {
        this.jdbc = jdbc;
        this.queryRepository = queryRepository;
        this.benchmarkRuns = benchmarkRuns;
        this.latencyRecorder = latencyRecorder;
        this.stateStore = stateStore;
        this.auditChain = auditChain;
        this.engine = engine;
        this.ruleConfigService = ruleConfigService;
    }

    @Cacheable(cacheNames = "analyticsSummary", key = "'summary'")
    @Transactional(readOnly = true)
    public Summary summary() {
        long start = System.nanoTime();

        Instant seriesEnd = Instant.now().truncatedTo(ChronoUnit.HOURS).plus(1, ChronoUnit.HOURS);
        Instant seriesStart = seriesEnd.minus(7, ChronoUnit.DAYS);
        Map<Instant, long[]> buckets = new TreeMap<>();
        for (Instant t = seriesStart; t.isBefore(seriesEnd); t = t.plus(1, ChronoUnit.HOURS)) {
            buckets.put(t, new long[3]);
        }
        Map<Decision, long[]> byDecision = new EnumMap<>(Decision.class);
        jdbc.query("SELECT bucket_start, decision, tx_count, score_sum FROM stats_hourly", rs -> {
            Decision decision = Decision.valueOf(rs.getString("decision"));
            long count = rs.getLong("tx_count");
            long[] totals = byDecision.computeIfAbsent(decision, d -> new long[2]);
            totals[0] += count;
            totals[1] += rs.getLong("score_sum");
            long[] bucket = buckets.get(rs.getTimestamp("bucket_start").toInstant());
            if (bucket != null) {
                bucket[0] += count;
                bucket[1] += decision.isFlagged() ? count : 0;
                bucket[2] += decision == Decision.BLOCK ? count : 0;
            }
        });
        long total = byDecision.values().stream().mapToLong(v -> v[0]).sum();
        long scoreSum = byDecision.values().stream().mapToLong(v -> v[1]).sum();
        long blocked = byDecision.getOrDefault(Decision.BLOCK, new long[2])[0];
        long review = byDecision.getOrDefault(Decision.REVIEW, new long[2])[0];
        long approved = byDecision.getOrDefault(Decision.APPROVE, new long[2])[0];
        long flagged = blocked + review;

        List<TierCount> tiers = new ArrayList<>();
        for (Decision decision : Decision.values()) {
            long count = byDecision.getOrDefault(decision, new long[2])[0];
            tiers.add(new TierCount(decision, count, pct(count, total)));
        }

        Map<String, long[]> hits = new LinkedHashMap<>();
        for (FraudRule rule : engine.rules()) {
            hits.put(rule.name(), new long[2]);
        }
        jdbc.query("SELECT rule_name, flagged, hits FROM stats_rule_hits", rs -> {
            long[] counter = hits.computeIfAbsent(rs.getString("rule_name"), k -> new long[2]);
            long count = rs.getLong("hits");
            counter[0] += count;
            if (rs.getBoolean("flagged")) {
                counter[1] += count;
            }
        });
        List<RuleHit> ruleHits = new ArrayList<>();
        for (FraudRule rule : engine.rules()) {
            long[] counter = hits.get(rule.name());
            ruleHits.add(new RuleHit(rule.name(), rule.displayName(), counter[0], counter[1]));
        }

        List<TimeBucket> series = new ArrayList<>(buckets.size());
        buckets.forEach((bucket, c) -> series.add(new TimeBucket(bucket, c[0], c[1], c[2])));
        List<TransactionSummary> alerts = queryRepository.findFlagged(FlaggedFilter.recent(0, 8), false).content();

        Performance performance = performance();
        long rulesEnabled = ruleConfigService.list().stream().filter(RuleConfigService.RuleView::enabled).count();
        EngineState engineState = new EngineState(stateStore.cachedAccounts(), stateStore.cachedFingerprints(),
                auditChain.headSequence(), auditChain.headHash(), (int) rulesEnabled, engine.rules().size());

        double elapsedMs = Math.round((System.nanoTime() - start) / 10_000.0) / 100.0;
        return new Summary(Instant.now(), total, flagged, blocked, review, approved, pct(flagged, total),
                total == 0 ? 0 : Math.round(scoreSum * 100.0 / total) / 100.0, tiers, ruleHits, series, alerts,
                performance, engineState, elapsedMs);
    }

    private Performance performance() {
        QueryLatencyRecorder.LatencyStats live = latencyRecorder.stats();
        BenchmarkRun peak = benchmarkRuns.findFirstByOrderByThroughputTxPerSecDesc().orElse(null);
        BenchmarkRun latest = benchmarkRuns.findFirstByOrderByCompletedAtDesc().orElse(null);
        return new Performance(
                peak == null ? 0 : peak.getThroughputTxPerSec(),
                latest == null ? null : latest.getElapsedMs(),
                latest == null ? null : latest.getP95QueryLatencyMs(),
                latest == null ? null : latest.getThroughputTxPerSec(),
                latest == null ? null : latest.getTotalTransactions(),
                latest == null ? null : latest.isSlaPassed(),
                latest == null ? null : latest.getCompletedAt(),
                live.p95Ms(),
                live.samples());
    }

    private static double pct(long part, long whole) {
        return whole == 0 ? 0.0 : Math.round(part * 10_000.0 / whole) / 100.0;
    }

    public record Summary(
            Instant generatedAt,
            long totalTransactions,
            long flaggedCount,
            long blockedCount,
            long reviewCount,
            long approvedCount,
            double flaggedRatePct,
            double avgRiskScore,
            List<TierCount> riskTiers,
            List<RuleHit> ruleHits,
            List<TimeBucket> timeSeries,
            List<TransactionSummary> recentAlerts,
            Performance performance,
            EngineState engine,
            double queryTimeMs) {
    }

    public record TierCount(Decision decision, long count, double pct) {
    }

    public record RuleHit(String rule, String displayName, long hits, long flaggedHits) {
    }

    public record TimeBucket(Instant bucket, long total, long flagged, long blocked) {
    }

    public record Performance(
            double peakThroughputTxPerSec,
            Long lastBenchmarkElapsedMs,
            Double lastBenchmarkP95Ms,
            Double lastBenchmarkThroughput,
            Integer lastBenchmarkTransactions,
            Boolean lastBenchmarkSlaPassed,
            Instant lastBenchmarkAt,
            double liveQueryP95Ms,
            int liveQuerySamples) {
    }

    public record EngineState(
            long cachedAccounts,
            long cachedFingerprints,
            long auditChainLength,
            String auditHeadHash,
            int rulesEnabled,
            int rulesTotal) {
    }
}

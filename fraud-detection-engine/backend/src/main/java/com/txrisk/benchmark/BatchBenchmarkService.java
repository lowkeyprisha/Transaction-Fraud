package com.txrisk.benchmark;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.SplittableRandom;
import java.util.UUID;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.cache.Cache;
import org.springframework.cache.CacheManager;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.txrisk.audit.AuditChainService;
import com.txrisk.benchmark.BenchmarkReport.Detection;
import com.txrisk.benchmark.BenchmarkReport.Latency;
import com.txrisk.benchmark.BenchmarkReport.ProbeSample;
import com.txrisk.benchmark.BenchmarkReport.ScenarioDetection;
import com.txrisk.benchmark.BenchmarkReport.Sla;
import com.txrisk.benchmark.SyntheticTransactionGenerator.GeneratedBatch;
import com.txrisk.benchmark.SyntheticTransactionGenerator.Scenario;
import com.txrisk.benchmark.SyntheticTransactionGenerator.SyntheticTransaction;
import com.txrisk.common.Tsid;
import com.txrisk.config.EngineProperties;
import com.txrisk.domain.BenchmarkRun;
import com.txrisk.domain.Decision;
import com.txrisk.domain.Transaction;
import com.txrisk.engine.FraudRule;
import com.txrisk.engine.RiskScoringEngine;
import com.txrisk.engine.RuleResult;
import com.txrisk.engine.ScoringResult;
import com.txrisk.query.FlaggedFilter;
import com.txrisk.query.FlaggedPage;
import com.txrisk.query.QueryLatencyRecorder;
import com.txrisk.query.TransactionQueryRepository;
import com.txrisk.repository.BenchmarkRunRepository;
import com.txrisk.service.BreakdownSerializer;
import com.txrisk.service.ScoredTransaction;
import com.txrisk.service.ScoredTransactionWriter;
import com.txrisk.web.ApiException;

/**
 * Generates, scores and persists N synthetic transactions as a two-stage pipeline:
 *
 * <pre>
 *   [scoring thread]  generate -> score (Caffeine state, CPU only) -> serialise breakdown -> chunk of 2,000
 *          |  bounded queue (backpressure)
 *   [writer thread]   one DB transaction per chunk: batched INSERT transactions + batched INSERT audit_logs
 * </pre>
 *
 * Scoring of chunk k+1 overlaps with the database write of chunk k. After ingestion, 50 timed
 * indexed queries measure read latency against the freshly loaded table.
 */
@Service
public class BatchBenchmarkService {

    private static final Logger log = LoggerFactory.getLogger(BatchBenchmarkService.class);
    private static final List<ScoredTransaction> POISON = new ArrayList<>(0);
    private static final int WARMUP_QUERIES = 5;
    private static final int JDBC_BATCH_SIZE = 1000;
    private static final int MAX_JOBS_RETAINED = 20;

    private final EngineProperties.Benchmark config;
    private final SyntheticTransactionGenerator generator;
    private final RiskScoringEngine engine;
    private final BreakdownSerializer serializer;
    private final ScoredTransactionWriter writer;
    private final TransactionQueryRepository queryRepository;
    private final AuditChainService auditChain;
    private final BenchmarkRunRepository runRepository;
    private final JdbcTemplate jdbc;
    private final ExecutorService executor;
    private final CacheManager cacheManager;
    private final ObjectMapper objectMapper;
    private final TransactionTemplate tx;
    private final Tsid tsid;

    private final Map<String, BenchmarkJob> jobs = new ConcurrentHashMap<>();
    private volatile BenchmarkJob active;

    public BatchBenchmarkService(EngineProperties properties, SyntheticTransactionGenerator generator,
                                 RiskScoringEngine engine, BreakdownSerializer serializer,
                                 ScoredTransactionWriter writer, TransactionQueryRepository queryRepository,
                                 AuditChainService auditChain, BenchmarkRunRepository runRepository,
                                 JdbcTemplate jdbc, @Qualifier("benchmarkExecutor") ExecutorService executor,
                                 CacheManager cacheManager, ObjectMapper objectMapper,
                                 PlatformTransactionManager transactionManager, Tsid tsid) {
        this.config = properties.benchmark();
        this.generator = generator;
        this.engine = engine;
        this.serializer = serializer;
        this.writer = writer;
        this.queryRepository = queryRepository;
        this.auditChain = auditChain;
        this.runRepository = runRepository;
        this.jdbc = jdbc;
        this.executor = executor;
        this.cacheManager = cacheManager;
        this.objectMapper = objectMapper;
        this.tx = new TransactionTemplate(transactionManager);
        this.tsid = tsid;
    }

    /** Starts an asynchronous benchmark job; only one job may run at a time. */
    public synchronized BenchmarkJob start(Integer requestedCount) {
        int count = validateCount(requestedCount);
        if (active != null && active.isActive()) {
            throw ApiException.conflict("Benchmark " + active.jobId() + " is already running");
        }
        BenchmarkJob job = new BenchmarkJob(UUID.randomUUID().toString(), count);
        register(job);
        executor.submit(() -> execute(job));
        return job;
    }

    /** Runs a benchmark on the calling thread (used by integration tests and the CLI profile). */
    public BenchmarkReport runSynchronously(int count) {
        BenchmarkJob job;
        synchronized (this) {
            if (active != null && active.isActive()) {
                throw ApiException.conflict("Benchmark " + active.jobId() + " is already running");
            }
            job = new BenchmarkJob(UUID.randomUUID().toString(), validateCount(count));
            register(job);
        }
        execute(job);
        if (job.status() == BenchmarkJob.Status.FAILED) {
            throw new IllegalStateException("Benchmark failed: " + job.snapshot().error());
        }
        return job.snapshot().report();
    }

    public Optional<BenchmarkJob> job(String jobId) {
        return Optional.ofNullable(jobs.get(jobId));
    }

    public Optional<BenchmarkJob> activeJob() {
        BenchmarkJob current = active;
        return current != null && current.isActive() ? Optional.of(current) : Optional.empty();
    }

    public List<BenchmarkRun> history() {
        return runRepository.findTop20ByOrderByCompletedAtDesc();
    }

    public Optional<BenchmarkReport> latestReport() {
        return runRepository.findFirstByOrderByCompletedAtDesc().map(this::parseReport);
    }

    public BenchmarkReport parseReport(BenchmarkRun run) {
        try {
            return objectMapper.readValue(run.getReportJson(), BenchmarkReport.class);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Corrupt benchmark report " + run.getJobId(), e);
        }
    }

    private void register(BenchmarkJob job) {
        active = job;
        jobs.put(job.jobId(), job);
        if (jobs.size() > MAX_JOBS_RETAINED) {
            jobs.values().stream()
                    .filter(j -> !j.isActive())
                    .min((a, b) -> a.snapshot().createdAt().compareTo(b.snapshot().createdAt()))
                    .ifPresent(oldest -> jobs.remove(oldest.jobId()));
        }
    }

    private int validateCount(Integer requested) {
        int count = requested == null ? config.defaultCount() : requested;
        if (count < 100 || count > config.maxCount()) {
            throw ApiException.badRequest("count must be between 100 and " + config.maxCount());
        }
        return count;
    }

    private void execute(BenchmarkJob job) {
        int count = job.snapshot().totalTransactions();
        try {
            job.start();
            Instant startedAt = Instant.now();

            job.phase(BenchmarkJob.Status.GENERATING, "Generating " + count + " synthetic transactions");
            long g0 = System.nanoTime();
            GeneratedBatch batch = generator.generate(count, config.accountCount(), config.fraudRatio(),
                    Instant.now(), Duration.ofDays(7), System.nanoTime());
            long generationMs = (System.nanoTime() - g0) / 1_000_000;

            job.phase(BenchmarkJob.Status.SCORING, "Scoring + batch persisting");
            IngestStats stats = ingest(job, batch);
            job.ingestFinished();
            long elapsedMs = job.elapsedMs();

            job.phase(BenchmarkJob.Status.MEASURING, "Running " + config.latencyProbeQueries()
                    + " timed indexed queries");
            refreshOptimizerStatistics();
            Latency latency = probeLatency(batch.accountIds());
            Long totalRows = jdbc.queryForObject("SELECT COUNT(*) FROM transactions", Long.class);

            BenchmarkReport report = buildReport(job, batch, stats, latency, generationMs, elapsedMs,
                    totalRows == null ? 0 : totalRows, startedAt);
            persistRun(report);
            evictAnalytics();
            job.complete(report);
            log.info("Benchmark {}: {} tx in {} ms ({} tx/s), p95 {} ms, flagged {}", job.jobId(),
                    report.totalTransactions(), report.elapsedMs(), report.throughputTxPerSec(),
                    report.p95QueryLatencyMs(), report.flaggedCount());
        } catch (Exception e) {
            Throwable cause = e instanceof ExecutionException && e.getCause() != null ? e.getCause() : e;
            log.error("Benchmark {} failed", job.jobId(), cause);
            job.fail(cause.getClass().getSimpleName() + ": " + cause.getMessage());
            evictAnalytics();
        }
    }

    private IngestStats ingest(BenchmarkJob job, GeneratedBatch batch) throws Exception {
        BlockingQueue<List<ScoredTransaction>> queue = new ArrayBlockingQueue<>(4);
        Future<Long> writerFuture = executor.submit(() -> {
            long persistNanos = 0;
            while (true) {
                List<ScoredTransaction> chunk = queue.take();
                if (chunk == POISON) {
                    return persistNanos;
                }
                long s = System.nanoTime();
                writer.persist(chunk);
                persistNanos += System.nanoTime() - s;
                job.persistedCounter().addAndGet(chunk.size());
            }
        });

        IngestStats stats = new IngestStats(engine.rules());
        int chunkSize = Math.max(100, config.chunkSize());
        List<ScoredTransaction> chunk = new ArrayList<>(chunkSize);
        long scoringNanos = 0;
        boolean completed = false;
        try {
            for (SyntheticTransaction synthetic : batch.transactions()) {
                long s = System.nanoTime();
                Transaction t = synthetic.transaction();
                ScoringResult result = engine.score(t, false);
                t.applyScore(result.score(), result.decision(), result.triggeredRulesCsv());
                chunk.add(new ScoredTransaction(t, result, serializer.toJson(t, result)));
                scoringNanos += System.nanoTime() - s;
                stats.record(synthetic, result);
                job.scoredCounter().incrementAndGet();
                if (chunk.size() == chunkSize) {
                    handOff(queue, chunk, writerFuture);
                    chunk = new ArrayList<>(chunkSize);
                }
            }
            if (!chunk.isEmpty()) {
                handOff(queue, chunk, writerFuture);
            }
            completed = true;
        } finally {
            if (!completed) {
                queue.clear(); // abort: drop chunks that were not written yet
            }
            // Tell the writer to stop once it has drained everything queued before this marker.
            while (!writerFuture.isDone() && !queue.offer(POISON, 50, TimeUnit.MILLISECONDS)) {
                Thread.onSpinWait();
            }
        }
        stats.persistenceMs = writerFuture.get() / 1_000_000;
        stats.scoringMs = scoringNanos / 1_000_000;
        return stats;
    }

    private static void handOff(BlockingQueue<List<ScoredTransaction>> queue, List<ScoredTransaction> chunk,
                                Future<Long> writerFuture) throws Exception {
        while (!queue.offer(chunk, 50, TimeUnit.MILLISECONDS)) {
            if (writerFuture.isDone()) {
                writerFuture.get(); // surfaces the writer's exception
                throw new IllegalStateException("Writer stopped unexpectedly");
            }
        }
    }

    /**
     * InnoDB recalculates persistent statistics asynchronously once ~10% of a table has changed, so straight
     * after a bulk load into a small or empty table the optimizer can still believe it holds a handful of rows
     * and choose a full scan plus filesort over the composite indexes. Refreshing the statistics after the load
     * (outside the timed ingestion window) is the standard bulk-load hygiene step; on MySQL it samples a few
     * index pages and completes in milliseconds.
     */
    private void refreshOptimizerStatistics() {
        long t0 = System.nanoTime();
        try {
            jdbc.execute("ANALYZE TABLE transactions");
            jdbc.execute("ANALYZE TABLE audit_logs");
            log.debug("Optimizer statistics refreshed in {} ms", (System.nanoTime() - t0) / 1_000_000);
        } catch (RuntimeException e) {
            log.warn("Could not refresh optimizer statistics: {}", e.getMessage());
        }
    }

    private Latency probeLatency(List<String> accountIds) {
        SplittableRandom rnd = new SplittableRandom();
        String[] rules = engine.rules().stream().map(FraudRule::name).toArray(String[]::new);
        for (int i = 0; i < WARMUP_QUERIES; i++) {
            queryRepository.findFlagged(FlaggedFilter.recent(i, 50), false);
        }
        int n = Math.max(1, config.latencyProbeQueries());
        List<ProbeSample> probes = new ArrayList<>(n);
        double[] samples = new double[n];
        for (int i = 0; i < n; i++) {
            FlaggedFilter filter;
            String label;
            switch (i % 5) {
                case 0 -> {
                    filter = FlaggedFilter.recent(rnd.nextInt(5), 50);
                    label = "flagged queue, newest first";
                }
                case 1 -> {
                    filter = new FlaggedFilter(Decision.BLOCK, 70, null, null, null, FlaggedFilter.Sort.SCORE,
                            rnd.nextInt(3), 50);
                    label = "BLOCK tier by score";
                }
                case 2 -> {
                    filter = new FlaggedFilter(Decision.REVIEW, 40 + rnd.nextInt(10), null, null, null,
                            FlaggedFilter.Sort.SCORE, rnd.nextInt(3), 50);
                    label = "REVIEW tier by score";
                }
                case 3 -> {
                    String account = accountIds.get(rnd.nextInt(accountIds.size()));
                    filter = new FlaggedFilter(null, null, null, account, null, FlaggedFilter.Sort.RECENT, 0, 50);
                    label = "account drill-down";
                }
                default -> {
                    String rule = rules[rnd.nextInt(rules.length)];
                    filter = new FlaggedFilter(null, null, rule, null, null, FlaggedFilter.Sort.RECENT,
                            rnd.nextInt(3), 50);
                    label = "flagged by rule " + rule;
                }
            }
            long s = System.nanoTime();
            FlaggedPage page = queryRepository.findFlagged(filter, false);
            double ms = (System.nanoTime() - s) / 1_000_000.0;
            samples[i] = ms;
            probes.add(new ProbeSample(label, page.accessPath(), Math.round(ms * 100.0) / 100.0,
                    page.totalElements()));
        }
        double[] sorted = samples.clone();
        Arrays.sort(sorted);
        double mean = Arrays.stream(samples).average().orElse(0);
        return new Latency(n, WARMUP_QUERIES,
                QueryLatencyRecorder.percentile(sorted, 50),
                QueryLatencyRecorder.percentile(sorted, 95),
                QueryLatencyRecorder.percentile(sorted, 99),
                Math.round(sorted[sorted.length - 1] * 100.0) / 100.0,
                Math.round(mean * 100.0) / 100.0,
                probes);
    }

    private BenchmarkReport buildReport(BenchmarkJob job, GeneratedBatch batch, IngestStats stats, Latency latency,
                                        long generationMs, long elapsedMs, long totalRows, Instant startedAt) {
        int total = batch.transactions().size();
        double throughput = elapsedMs <= 0 ? 0 : Math.round(total / (elapsedMs / 1000.0) * 10.0) / 10.0;
        int flagged = stats.blocked + stats.review;

        Map<String, Integer> injected = new LinkedHashMap<>();
        Map<String, ScenarioDetection> perScenario = new LinkedHashMap<>();
        for (Scenario scenario : Scenario.values()) {
            if (scenario == Scenario.NONE) {
                continue;
            }
            injected.put(scenario.name(), batch.scenarioTransactions().getOrDefault(scenario, 0));
            int attacks = stats.attackCount.getOrDefault(scenario, 0);
            int detected = stats.attackDetected.getOrDefault(scenario, 0);
            perScenario.put(scenario.name(), new ScenarioDetection(attacks, detected, pct(detected, attacks)));
        }
        Detection detection = new Detection(injected, batch.expectedFraudCount(), stats.truePositives,
                stats.falsePositives, stats.falseNegatives,
                pct(stats.truePositives, stats.truePositives + stats.falseNegatives),
                pct(stats.truePositives, stats.truePositives + stats.falsePositives),
                perScenario);

        Sla sla = new Sla(config.slaElapsedMs(), elapsedMs < config.slaElapsedMs(),
                config.slaP95Ms(), latency.p95Ms() < config.slaP95Ms());

        return new BenchmarkReport(job.jobId(), batch.runTag(), total, batch.accountIds().size(),
                Math.max(100, config.chunkSize()), JDBC_BATCH_SIZE, generationMs, stats.scoringMs,
                stats.persistenceMs, elapsedMs, throughput, flagged, stats.blocked, stats.review, stats.approved,
                pct(flagged, total), stats.ruleHits, detection, latency, latency.p95Ms(),
                total, auditChain.headSequence(), auditChain.headHash(), totalRows, sla, startedAt, Instant.now());
    }

    private void persistRun(BenchmarkReport report) throws JsonProcessingException {
        String json = objectMapper.writeValueAsString(report);
        tx.executeWithoutResult(status -> runRepository.save(new BenchmarkRun(tsid.next(), report.jobId(),
                report.startedAt(), report.completedAt(), report.totalTransactions(), report.elapsedMs(),
                report.throughputTxPerSec(), report.flaggedCount(), report.p95QueryLatencyMs(),
                report.sla().allPassed(), json)));
    }

    private void evictAnalytics() {
        Cache cache = cacheManager.getCache("analyticsSummary");
        if (cache != null) {
            cache.clear();
        }
    }

    private static double pct(int part, int whole) {
        return whole == 0 ? 0.0 : Math.round(part * 10_000.0 / whole) / 100.0;
    }

    /** Counters accumulated on the scoring thread. */
    private static final class IngestStats {
        final Map<String, Long> ruleHits = new LinkedHashMap<>();
        final Map<Scenario, Integer> attackCount = new EnumMap<>(Scenario.class);
        final Map<Scenario, Integer> attackDetected = new EnumMap<>(Scenario.class);
        int blocked;
        int review;
        int approved;
        int truePositives;
        int falsePositives;
        int falseNegatives;
        long scoringMs;
        long persistenceMs;

        IngestStats(List<FraudRule> rules) {
            rules.forEach(rule -> ruleHits.put(rule.name(), 0L));
        }

        void record(SyntheticTransaction synthetic, ScoringResult result) {
            switch (result.decision()) {
                case BLOCK -> blocked++;
                case REVIEW -> review++;
                default -> approved++;
            }
            for (RuleResult r : result.results()) {
                if (r.triggered()) {
                    ruleHits.merge(r.rule(), 1L, Long::sum);
                }
            }
            boolean flagged = result.decision().isFlagged();
            if (synthetic.expectedFraud()) {
                attackCount.merge(synthetic.scenario(), 1, Integer::sum);
                if (flagged) {
                    truePositives++;
                    attackDetected.merge(synthetic.scenario(), 1, Integer::sum);
                } else {
                    falseNegatives++;
                }
            } else if (flagged) {
                falsePositives++;
            }
        }
    }
}

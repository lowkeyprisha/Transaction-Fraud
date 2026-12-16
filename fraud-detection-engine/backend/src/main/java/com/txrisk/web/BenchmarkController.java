package com.txrisk.web;

import java.util.List;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.txrisk.benchmark.BatchBenchmarkService;
import com.txrisk.benchmark.BenchmarkJob;
import com.txrisk.benchmark.BenchmarkReport;
import com.txrisk.domain.BenchmarkRun;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;

@RestController
@RequestMapping("/api/v1/benchmark")
@Tag(name = "Benchmark", description = "100K synthetic ingestion and latency benchmark")
public class BenchmarkController {

    private final BatchBenchmarkService service;

    public BenchmarkController(BatchBenchmarkService service) {
        this.service = service;
    }

    @PostMapping("/run")
    @Operation(summary = "Start a synthetic batch benchmark (asynchronous)",
            description = "Returns 202 with a jobId; poll GET /api/v1/benchmark/status/{jobId} for live progress.")
    public ResponseEntity<BenchmarkJob.BenchmarkStatus> run(@RequestParam(required = false) Integer count) {
        BenchmarkJob job = service.start(count);
        return ResponseEntity.status(HttpStatus.ACCEPTED).body(job.snapshot());
    }

    @GetMapping("/status/{jobId}")
    @Operation(summary = "Live progress / final report of a benchmark job")
    public BenchmarkJob.BenchmarkStatus status(@PathVariable String jobId) {
        return service.job(jobId).map(BenchmarkJob::snapshot)
                .orElseThrow(() -> ApiException.notFound("Unknown benchmark job " + jobId));
    }

    @GetMapping("/active")
    @Operation(summary = "The currently running job, if any (204 when idle)")
    public ResponseEntity<BenchmarkJob.BenchmarkStatus> active() {
        return service.activeJob().map(job -> ResponseEntity.ok(job.snapshot()))
                .orElseGet(() -> ResponseEntity.noContent().build());
    }

    @GetMapping("/latest")
    @Operation(summary = "Report of the most recent completed benchmark")
    public BenchmarkReport latest() {
        return service.latestReport().orElseThrow(() -> ApiException.notFound("No benchmark has been run yet"));
    }

    @GetMapping("/history")
    @Operation(summary = "Last 20 benchmark runs")
    public List<RunSummary> history() {
        return service.history().stream().map(RunSummary::from).toList();
    }

    public record RunSummary(String jobId, java.time.Instant completedAt, int totalTransactions, long elapsedMs,
                             double throughputTxPerSec, int flaggedCount, double p95QueryLatencyMs,
                             boolean slaPassed) {
        static RunSummary from(BenchmarkRun run) {
            return new RunSummary(run.getJobId(), run.getCompletedAt(), run.getTotalTransactions(), run.getElapsedMs(),
                    run.getThroughputTxPerSec(), run.getFlaggedCount(), run.getP95QueryLatencyMs(), run.isSlaPassed());
        }
    }
}

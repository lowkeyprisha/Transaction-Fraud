package com.txrisk.repository;

import java.util.List;
import java.util.Optional;

import org.springframework.data.repository.Repository;

import com.txrisk.domain.BenchmarkRun;

public interface BenchmarkRunRepository extends Repository<BenchmarkRun, Long> {

    BenchmarkRun save(BenchmarkRun run);

    List<BenchmarkRun> findTop20ByOrderByCompletedAtDesc();

    Optional<BenchmarkRun> findFirstByOrderByCompletedAtDesc();

    Optional<BenchmarkRun> findFirstByOrderByThroughputTxPerSecDesc();
}

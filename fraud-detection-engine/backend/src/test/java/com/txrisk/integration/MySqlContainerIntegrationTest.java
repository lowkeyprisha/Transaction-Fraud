package com.txrisk.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.MySQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import com.txrisk.benchmark.BatchBenchmarkService;
import com.txrisk.benchmark.BenchmarkReport;
import com.txrisk.domain.Decision;
import com.txrisk.query.FlaggedFilter;
import com.txrisk.query.TransactionQueryRepository;

/**
 * Runs against a real MySQL 8 in Docker (Testcontainers). Skipped automatically when no Docker
 * daemon is available, in which case the H2 suites above still cover the behaviour.
 */
@SpringBootTest
@Testcontainers(disabledWithoutDocker = true)
class MySqlContainerIntegrationTest {

    @Container
    @SuppressWarnings("resource")
    static final MySQLContainer<?> MYSQL = new MySQLContainer<>("mysql:8.0")
            .withDatabaseName("fraud_engine")
            .withCommand("--skip-log-bin", "--innodb-buffer-pool-size=512M", "--innodb-redo-log-capacity=512M");

    @DynamicPropertySource
    static void datasource(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", () -> MYSQL.getJdbcUrl()
                + "?rewriteBatchedStatements=true&cachePrepStmts=true&useServerPrepStmts=true"
                + "&connectionTimeZone=UTC&forceConnectionTimeZoneToSession=true");
        registry.add("spring.datasource.username", MYSQL::getUsername);
        registry.add("spring.datasource.password", MYSQL::getPassword);
    }

    @Autowired
    private BatchBenchmarkService benchmark;
    @Autowired
    private TransactionQueryRepository queries;
    @Autowired
    private JdbcTemplate jdbc;

    @Test
    @DisplayName("MySQL: 20K ingestion meets a pro-rated SLA, queries use the intended indexes, ledger is append-only")
    void endToEndOnMySql() {
        BenchmarkReport report = benchmark.runSynchronously(20_000);
        assertThat(report.elapsedMs()).isLessThan(40_000L * 20_000 / 100_000 * 2); // generous for CI runners
        assertThat(report.latency().p95Ms()).isLessThan(80.0);
        assertThat(report.detection().recallPct()).isGreaterThanOrEqualTo(95.0);

        assertThat(queries.findFlagged(FlaggedFilter.recent(0, 25), true).explainedKey())
                .isEqualTo("idx_flagged_created");
        assertThat(queries.findFlagged(new FlaggedFilter(Decision.BLOCK, 70, null, null, null,
                FlaggedFilter.Sort.SCORE, 0, 25), true).explainedKey()).isEqualTo("idx_decision_score");

        Long rows = jdbc.queryForObject("SELECT COUNT(*) FROM audit_logs", Long.class);
        assertThat(rows).isEqualTo(20_000L);
        assertThatThrownBy(() -> jdbc.update("UPDATE audit_logs SET risk_score = 0 WHERE sequence_num = 1"))
                .hasMessageContaining("append-only");
        assertThatThrownBy(() -> jdbc.update("DELETE FROM audit_logs WHERE sequence_num = 1"))
                .hasMessageContaining("append-only");
    }
}

package com.txrisk.integration;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Comparator;
import java.util.List;

import org.hibernate.SessionFactory;
import org.hibernate.stat.Statistics;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.TestMethodOrder;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

import com.txrisk.audit.AuditChainService;
import com.txrisk.audit.AuditVerificationResult;
import com.txrisk.benchmark.BatchBenchmarkService;
import com.txrisk.benchmark.BenchmarkReport;
import com.txrisk.domain.Decision;
import com.txrisk.query.FlaggedFilter;
import com.txrisk.query.FlaggedPage;
import com.txrisk.query.TransactionQueryRepository;
import com.txrisk.query.TransactionSummary;

import jakarta.persistence.EntityManagerFactory;

/**
 * Repository/service integration test on H2 (MySQL mode) with the real Flyway schema: batch
 * ingestion through Hibernate JDBC batching, rollup consistency, the indexed flagged queries and
 * the audit chain.
 */
@SpringBootTest
@ActiveProfiles("test")
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class BatchPersistenceIntegrationTest {

    private static final int COUNT = 6_000;

    @Autowired
    private BatchBenchmarkService benchmark;
    @Autowired
    private TransactionQueryRepository queries;
    @Autowired
    private AuditChainService auditChain;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private EntityManagerFactory entityManagerFactory;

    private BenchmarkReport report;
    private long txBefore;
    private long auditBefore;
    private Statistics statistics;

    @BeforeAll
    void ingest() {
        txBefore = count("SELECT COUNT(*) FROM transactions");
        auditBefore = count("SELECT COUNT(*) FROM audit_logs");
        statistics = entityManagerFactory.unwrap(SessionFactory.class).getStatistics();
        statistics.clear();
        report = benchmark.runSynchronously(COUNT);
    }

    private long count(String sql, Object... args) {
        Long value = jdbc.queryForObject(sql, Long.class, args);
        return value == null ? 0 : value;
    }

    @Test
    @Order(1)
    @DisplayName("every scored transaction and its ledger entry are persisted")
    void persistsTransactionsAndAuditEntries() {
        assertThat(report.totalTransactions()).isEqualTo(COUNT);
        assertThat(count("SELECT COUNT(*) FROM transactions") - txBefore).isEqualTo(COUNT);
        assertThat(count("SELECT COUNT(*) FROM audit_logs") - auditBefore).isEqualTo(COUNT);
        assertThat(report.flaggedCount()).isEqualTo(report.blockedCount() + report.reviewCount());
        assertThat(report.flaggedCount() + report.approvedCount()).isEqualTo(COUNT);
    }

    @Test
    @Order(2)
    @DisplayName("Hibernate JDBC batching is active: statements prepared << rows inserted")
    void insertsAreBatched() {
        long inserted = statistics.getEntityInsertCount();
        long prepared = statistics.getPrepareStatementCount();
        assertThat(inserted).isGreaterThanOrEqualTo(2L * COUNT);
        // With IDENTITY keys every row would need its own statement execution; with assigned TSIDs
        // and batch_size=1000 the whole run needs only a handful of prepared statements.
        assertThat(prepared).as("prepared=%d inserted=%d", prepared, inserted).isLessThan(inserted / 100);
    }

    @Test
    @Order(3)
    @DisplayName("injected fraud is detected and counted per rule")
    void detectsInjectedFraud() {
        assertThat(report.detection().expectedFraud()).isPositive();
        assertThat(report.detection().recallPct()).isGreaterThanOrEqualTo(95.0);
        assertThat(report.detection().precisionPct()).isGreaterThanOrEqualTo(70.0);
        assertThat(report.ruleHitCounts()).containsKeys("VELOCITY", "AMOUNT_ANOMALY", "DUPLICATE", "GEO_MISMATCH",
                "HIGH_RISK_CONTEXT");
        report.ruleHitCounts().values().forEach(hits -> assertThat(hits).isPositive());
        assertThat(report.latency().samples()).isEqualTo(20);
    }

    @Test
    @Order(4)
    @DisplayName("rollups are maintained in the same transaction and match the detail rows")
    void rollupsMatchDetailRows() {
        assertThat(count("SELECT COALESCE(SUM(tx_count), 0) FROM stats_hourly"))
                .isEqualTo(count("SELECT COUNT(*) FROM transactions"));
        assertThat(count("SELECT COALESCE(SUM(tx_count), 0) FROM stats_hourly WHERE decision = 'BLOCK'"))
                .isEqualTo(count("SELECT COUNT(*) FROM transactions WHERE decision = 'BLOCK'"));
        assertThat(count("SELECT COALESCE(SUM(hits), 0) FROM stats_rule_hits WHERE rule_name = 'DUPLICATE'"))
                .isEqualTo(count("SELECT COUNT(*) FROM transactions WHERE triggered_rules LIKE '%DUPLICATE%'"));
    }

    @Test
    @Order(5)
    @DisplayName("flagged queue: only REVIEW/BLOCK, newest first, total matches COUNT(*)")
    void flaggedQueue() {
        FlaggedPage page = queries.findFlagged(FlaggedFilter.recent(0, 100), true);
        assertThat(page.content()).isNotEmpty();
        assertThat(page.content()).allMatch(t -> t.decision() != Decision.APPROVE);
        assertThat(page.content()).isSortedAccordingTo(Comparator.comparing(TransactionSummary::createdAt).reversed());
        assertThat(page.totalElements()).isEqualTo(count("SELECT COUNT(*) FROM transactions WHERE is_flagged = TRUE"));
        assertThat(page.queryTimeMs()).isPositive();
        assertThat(page.accessPath()).isEqualTo("idx_flagged_created");
        assertThat(page.explainedKey()).isNotBlank();

        FlaggedPage second = queries.findFlagged(FlaggedFilter.recent(1, 100), false);
        assertThat(second.content()).doesNotContainAnyElementsOf(page.content());
    }

    @Test
    @Order(6)
    @DisplayName("decision + minScore filter is ordered by score (idx_decision_score)")
    void decisionTier() {
        FlaggedPage page = queries.findFlagged(new FlaggedFilter(Decision.BLOCK, 80, null, null, null,
                FlaggedFilter.Sort.SCORE, 0, 200), false);
        assertThat(page.content()).allMatch(t -> t.decision() == Decision.BLOCK && t.riskScore() >= 80);
        assertThat(page.content()).isSortedAccordingTo(Comparator.comparingInt(TransactionSummary::riskScore).reversed());
        assertThat(page.totalElements()).isEqualTo(
                count("SELECT COUNT(*) FROM transactions WHERE decision = 'BLOCK' AND risk_score >= 80"));
    }

    @Test
    @Order(7)
    @DisplayName("rule, account and search filters return exactly the matching rows")
    void ruleAccountAndSearchFilters() {
        FlaggedPage byRule = queries.findFlagged(new FlaggedFilter(null, null, "GEO_MISMATCH", null, null,
                FlaggedFilter.Sort.RECENT, 0, 200), false);
        assertThat(byRule.content()).isNotEmpty().allMatch(t -> t.triggeredRules().contains("GEO_MISMATCH"));
        assertThat(byRule.totalElements()).isEqualTo(count(
                "SELECT COUNT(*) FROM transactions WHERE is_flagged = TRUE AND triggered_rules LIKE '%GEO_MISMATCH%'"));

        String account = byRule.content().get(0).accountId();
        FlaggedPage byAccount = queries.findFlagged(new FlaggedFilter(null, null, null, account, null,
                FlaggedFilter.Sort.RECENT, 0, 50), false);
        assertThat(byAccount.accessPath()).isEqualTo("idx_account_created");
        assertThat(byAccount.content()).isNotEmpty().allMatch(t -> t.accountId().equals(account));

        String txId = byRule.content().get(0).id();
        FlaggedPage byId = queries.findFlagged(new FlaggedFilter(null, null, null, null, txId,
                FlaggedFilter.Sort.RECENT, 0, 10), false);
        assertThat(byId.content()).extracting(TransactionSummary::id).containsExactly(txId);
    }

    @Test
    @Order(8)
    @DisplayName("account history loader returns newest-first rows for state hydration")
    void accountHistoryLoader() {
        String account = queries.findFlagged(FlaggedFilter.recent(0, 1), false).content().get(0).accountId();
        List<com.txrisk.domain.Transaction> history = queries.loadRecent(account, 50);
        assertThat(history).isNotEmpty();
        assertThat(history).isSortedAccordingTo(
                Comparator.comparing(com.txrisk.domain.Transaction::getCreatedAt).reversed());
        assertThat(history).allMatch(t -> t.getDecision() != null);
    }

    @Test
    @Order(9)
    @DisplayName("the full hash chain verifies after a batch run")
    void auditChainVerifies() {
        AuditVerificationResult result = auditChain.verifyChain();
        assertThat(result.valid()).as(result.reason()).isTrue();
        assertThat(result.entriesVerified()).isEqualTo(result.chainLength());
        assertThat(result.headHash()).isEqualTo(auditChain.headHash());
        assertThat(report.auditHeadSequence()).isEqualTo(auditChain.currentLength());
    }
}

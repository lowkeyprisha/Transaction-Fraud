package com.txrisk.audit;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Function;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import com.txrisk.common.HashUtils;
import com.txrisk.common.Tsid;
import com.txrisk.domain.AuditLog;
import com.txrisk.domain.Decision;

import jakarta.annotation.PostConstruct;

/**
 * Owner of the append-only, SHA-256 hash-chained audit ledger.
 *
 * <p>Appends are serialised by a lock that is held for the whole database transaction, so the
 * in-memory chain head can only advance after the rows that extend it have committed. If the
 * transaction rolls back the head is left untouched and the next append re-uses the same sequence
 * number. The UNIQUE index on {@code sequence_num} guarantees the chain can never fork.
 */
@Service
public class AuditChainService {

    private static final Logger log = LoggerFactory.getLogger(AuditChainService.class);
    private static final int VERIFY_PAGE_SIZE = 5_000;

    private final JdbcTemplate jdbc;
    private final TransactionTemplate transactionTemplate;
    private final Tsid tsid;
    private final ReentrantLock lock = new ReentrantLock(true);

    private volatile long headSequence;
    private volatile String headHash = HashUtils.GENESIS_HASH;

    public AuditChainService(JdbcTemplate jdbc, PlatformTransactionManager transactionManager, Tsid tsid) {
        this.jdbc = jdbc;
        this.transactionTemplate = new TransactionTemplate(transactionManager);
        this.tsid = tsid;
    }

    @PostConstruct
    public void loadHead() {
        lock.lock();
        try {
            List<Object[]> head = jdbc.query(
                    "SELECT sequence_num, current_hash FROM audit_logs ORDER BY sequence_num DESC LIMIT 1",
                    (rs, i) -> new Object[]{rs.getLong(1), rs.getString(2)});
            if (head.isEmpty()) {
                headSequence = 0;
                headHash = HashUtils.GENESIS_HASH;
            } else {
                headSequence = (Long) head.get(0)[0];
                headHash = (String) head.get(0)[1];
            }
            log.info("Audit ledger head: seq={} hash={}", headSequence, headHash);
        } finally {
            lock.unlock();
        }
    }

    /**
     * Executes {@code work} in a single database transaction while holding the chain lock. The work
     * receives a {@link ChainAppender} positioned at the current head and must persist every entry it
     * creates. The new head is published only after a successful commit.
     */
    public <T> T appendAtomically(Function<ChainAppender, T> work) {
        lock.lock();
        try {
            ChainAppender appender = new ChainAppender(headSequence, headHash, tsid::next);
            T result;
            try {
                result = transactionTemplate.execute(status -> work.apply(appender));
            } catch (RuntimeException e) {
                // Another writer (e.g. a second instance) may have advanced the chain: re-sync.
                reloadQuietly();
                throw e;
            }
            headSequence = appender.lastSequence();
            headHash = appender.lastHash();
            return result;
        } finally {
            lock.unlock();
        }
    }

    /** Re-computes every hash and link of the ledger, streaming in keyset pages. */
    public AuditVerificationResult verifyChain() {
        long start = System.nanoTime();
        ChainVerifier verifier = new ChainVerifier();
        long cursor = 0;
        boolean ok = true;
        while (ok) {
            List<AuditLog> page = jdbc.query(
                    "SELECT id, sequence_num, transaction_id, decision, risk_score, rule_breakdown_json, prev_hash, "
                            + "current_hash, logged_at FROM audit_logs WHERE sequence_num > ? "
                            + "ORDER BY sequence_num ASC LIMIT " + VERIFY_PAGE_SIZE,
                    AuditChainService::mapRow, cursor);
            if (page.isEmpty()) {
                break;
            }
            for (AuditLog entry : page) {
                if (!verifier.accept(entry)) {
                    ok = false;
                    break;
                }
            }
            cursor = page.get(page.size() - 1).getSequenceNum();
        }
        double elapsedMs = Math.round((System.nanoTime() - start) / 10_000.0) / 100.0;
        long chainLength = currentLength();
        ChainVerifier.Failure failure = verifier.failure();
        if (failure == null) {
            return new AuditVerificationResult(true, verifier.verifiedCount(), chainLength, verifier.headHash(),
                    null, null, null, null, null, elapsedMs, Instant.now());
        }
        log.warn("Audit chain verification FAILED at seq {}: {}", failure.sequenceNum(), failure.reason());
        return new AuditVerificationResult(false, verifier.verifiedCount(), chainLength, verifier.headHash(),
                failure.sequenceNum(), Tsid.encode(failure.transactionId()), failure.reason(),
                failure.expectedHash(), failure.actualHash(), elapsedMs, Instant.now());
    }

    /**
     * Verifies a single entry: its own hash and its link to the predecessor. Used by the
     * transaction inspector to show a per-record "verified" badge without scanning the whole chain.
     */
    public boolean verifyEntry(AuditLog entry) {
        if (!AuditHasher.recompute(entry).equals(entry.getCurrentHash())) {
            return false;
        }
        if (entry.getSequenceNum() == 1) {
            return HashUtils.GENESIS_HASH.equals(entry.getPrevHash());
        }
        List<String> previous = jdbc.query("SELECT current_hash FROM audit_logs WHERE sequence_num = ?",
                (rs, i) -> rs.getString(1), entry.getSequenceNum() - 1);
        return !previous.isEmpty() && previous.get(0).equals(entry.getPrevHash());
    }

    /**
     * Chain length = head sequence (sequences are gap-free from 1). Deliberately not MAX(): MySQL 8.0
     * does not optimise MIN/MAX away on a DESC index and would scan it fully, while
     * ORDER BY ... DESC LIMIT 1 reads exactly one entry of idx_audit_seq.
     */
    public long currentLength() {
        List<Long> head = jdbc.query("SELECT sequence_num FROM audit_logs ORDER BY sequence_num DESC LIMIT 1",
                (rs, i) -> rs.getLong(1));
        return head.isEmpty() ? 0 : head.get(0);
    }

    public long headSequence() {
        return headSequence;
    }

    public String headHash() {
        return headHash;
    }

    private void reloadQuietly() {
        try {
            List<Object[]> head = jdbc.query(
                    "SELECT sequence_num, current_hash FROM audit_logs ORDER BY sequence_num DESC LIMIT 1",
                    (rs, i) -> new Object[]{rs.getLong(1), rs.getString(2)});
            if (!head.isEmpty()) {
                headSequence = (Long) head.get(0)[0];
                headHash = (String) head.get(0)[1];
            }
        } catch (RuntimeException e) {
            log.warn("Could not re-sync audit head: {}", e.getMessage());
        }
    }

    static AuditLog mapRow(ResultSet rs, int rowNum) throws SQLException {
        return new AuditLog(
                rs.getLong("id"),
                rs.getLong("sequence_num"),
                rs.getLong("transaction_id"),
                Decision.valueOf(rs.getString("decision")),
                rs.getInt("risk_score"),
                rs.getString("rule_breakdown_json"),
                rs.getString("prev_hash"),
                rs.getString("current_hash"),
                rs.getTimestamp("logged_at").toInstant());
    }
}

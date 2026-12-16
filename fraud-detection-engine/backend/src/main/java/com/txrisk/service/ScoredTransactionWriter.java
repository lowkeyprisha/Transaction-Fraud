package com.txrisk.service;

import java.util.ArrayList;
import java.util.List;

import org.springframework.stereotype.Service;

import com.txrisk.audit.AuditChainService;
import com.txrisk.audit.ChainAppender;
import com.txrisk.domain.AuditLog;
import com.txrisk.query.StatsRollupRepository;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;

/**
 * Persists scored transactions and their ledger entries atomically.
 *
 * <p>With assigned TSID keys, {@code EntityManager.persist} queues the INSERTs, and a single flush
 * sends them as JDBC batches of {@code hibernate.jdbc.batch_size} (1,000). {@code order_inserts}
 * groups the statements per table, and Connector/J's {@code rewriteBatchedStatements} turns each
 * batch into one multi-row INSERT: 2,000 transactions + 2,000 audit rows cost about four round trips.
 * The persistence context is cleared after each chunk so memory stays flat across 100K+ rows, and
 * the dashboard rollups are upserted in the same transaction.
 */
@Service
public class ScoredTransactionWriter {

    @PersistenceContext
    private EntityManager entityManager;

    private final AuditChainService auditChain;
    private final StatsRollupRepository rollups;

    public ScoredTransactionWriter(AuditChainService auditChain, StatsRollupRepository rollups) {
        this.auditChain = auditChain;
        this.rollups = rollups;
    }

    public List<AuditLog> persist(List<ScoredTransaction> batch) {
        if (batch.isEmpty()) {
            return List.of();
        }
        return auditChain.appendAtomically((ChainAppender appender) -> {
            List<AuditLog> entries = new ArrayList<>(batch.size());
            for (ScoredTransaction scored : batch) {
                entityManager.persist(scored.transaction());
            }
            for (ScoredTransaction scored : batch) {
                AuditLog entry = appender.append(scored.transaction().getId(), scored.result().decision(),
                        scored.result().score(), scored.breakdownJson());
                entityManager.persist(entry);
                entries.add(entry);
            }
            entityManager.flush();
            entityManager.clear();
            rollups.apply(batch); // same transaction: rollups can never drift from detail rows
            return entries;
        });
    }
}

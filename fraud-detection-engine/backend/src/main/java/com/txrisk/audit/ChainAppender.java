package com.txrisk.audit;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.function.LongSupplier;

import com.txrisk.domain.AuditLog;
import com.txrisk.domain.Decision;

/**
 * Hands out correctly linked ledger entries. Each appender starts from a snapshot of the chain head;
 * {@link AuditChainService} only publishes the new head once the database transaction commits.
 */
public final class ChainAppender {

    private final LongSupplier idSupplier;
    private long lastSequence;
    private String lastHash;
    private int appended;

    public ChainAppender(long lastSequence, String lastHash, LongSupplier idSupplier) {
        this.lastSequence = lastSequence;
        this.lastHash = lastHash;
        this.idSupplier = idSupplier;
    }

    public AuditLog append(long transactionId, Decision decision, int riskScore, String ruleBreakdownJson) {
        return append(transactionId, decision, riskScore, ruleBreakdownJson, Instant.now());
    }

    public AuditLog append(long transactionId, Decision decision, int riskScore, String ruleBreakdownJson,
                           Instant loggedAt) {
        long sequence = lastSequence + 1;
        Instant at = loggedAt.truncatedTo(ChronoUnit.MILLIS); // DATETIME(3) precision
        String prevHash = lastHash;
        String currentHash = AuditHasher.hash(sequence, transactionId, decision, riskScore, at, ruleBreakdownJson,
                prevHash);
        AuditLog entry = new AuditLog(idSupplier.getAsLong(), sequence, transactionId, decision, riskScore,
                ruleBreakdownJson, prevHash, currentHash, at);
        lastSequence = sequence;
        lastHash = currentHash;
        appended++;
        return entry;
    }

    public long lastSequence() {
        return lastSequence;
    }

    public String lastHash() {
        return lastHash;
    }

    public int appended() {
        return appended;
    }
}

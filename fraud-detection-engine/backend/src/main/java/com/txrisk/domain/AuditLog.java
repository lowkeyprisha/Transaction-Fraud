package com.txrisk.domain;

import java.time.Instant;

import org.hibernate.annotations.Immutable;
import org.springframework.data.domain.Persistable;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.PostLoad;
import jakarta.persistence.PostPersist;
import jakarta.persistence.Table;
import jakarta.persistence.Transient;

/**
 * One link of the append-only audit ledger: {@code currentHash = SHA256(payload + prevHash)}.
 * Mapped {@link Immutable}: Hibernate never issues UPDATEs for it, the class has no setters, and
 * no API endpoint can modify or delete it.
 */
@Entity
@Immutable
@Table(name = "audit_logs")
public class AuditLog implements Persistable<Long> {

    @Id
    @Column(name = "id", nullable = false, updatable = false)
    private Long id;

    @Column(name = "sequence_num", nullable = false, updatable = false)
    private long sequenceNum;

    @Column(name = "transaction_id", nullable = false, updatable = false)
    private long transactionId;

    @Enumerated(EnumType.STRING)
    @Column(name = "decision", nullable = false, updatable = false, length = 8)
    private Decision decision;

    @Column(name = "risk_score", nullable = false, updatable = false)
    private int riskScore;

    @Column(name = "rule_breakdown_json", nullable = false, updatable = false, columnDefinition = "TEXT")
    private String ruleBreakdownJson;

    @Column(name = "prev_hash", nullable = false, updatable = false, length = 64)
    private String prevHash;

    @Column(name = "current_hash", nullable = false, updatable = false, length = 64)
    private String currentHash;

    @Column(name = "logged_at", nullable = false, updatable = false)
    private Instant loggedAt;

    @Transient
    private boolean isNew = true;

    protected AuditLog() {
    }

    public AuditLog(long id, long sequenceNum, long transactionId, Decision decision, int riskScore,
                    String ruleBreakdownJson, String prevHash, String currentHash, Instant loggedAt) {
        this.id = id;
        this.sequenceNum = sequenceNum;
        this.transactionId = transactionId;
        this.decision = decision;
        this.riskScore = riskScore;
        this.ruleBreakdownJson = ruleBreakdownJson;
        this.prevHash = prevHash;
        this.currentHash = currentHash;
        this.loggedAt = loggedAt;
    }

    @PostLoad
    @PostPersist
    void markNotNew() {
        this.isNew = false;
    }

    @Override
    public Long getId() {
        return id;
    }

    @Override
    public boolean isNew() {
        return isNew;
    }

    public long getSequenceNum() {
        return sequenceNum;
    }

    public long getTransactionId() {
        return transactionId;
    }

    public Decision getDecision() {
        return decision;
    }

    public int getRiskScore() {
        return riskScore;
    }

    public String getRuleBreakdownJson() {
        return ruleBreakdownJson;
    }

    public String getPrevHash() {
        return prevHash;
    }

    public String getCurrentHash() {
        return currentHash;
    }

    public Instant getLoggedAt() {
        return loggedAt;
    }
}

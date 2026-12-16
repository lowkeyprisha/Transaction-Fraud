package com.txrisk.audit;

import java.time.Instant;

import com.txrisk.common.HashUtils;
import com.txrisk.common.Tsid;
import com.txrisk.domain.AuditLog;
import com.txrisk.domain.Decision;

/**
 * Canonical hashing for the audit ledger:
 *
 * <pre>
 *   payload     = seq | txId | decision | riskScore | loggedAtEpochMillis | ruleBreakdownJson
 *   currentHash = SHA-256( payload + prevHash )
 * </pre>
 *
 * Every field that carries meaning is inside the payload, and each entry embeds its predecessor's
 * hash, so changing, deleting or re-ordering any row breaks every hash after it.
 */
public final class AuditHasher {

    private AuditHasher() {
    }

    public static String payload(long sequenceNum, long transactionId, Decision decision, int riskScore,
                                 Instant loggedAt, String ruleBreakdownJson) {
        return sequenceNum + "|" + Tsid.encode(transactionId) + "|" + decision.name() + "|" + riskScore + "|"
                + loggedAt.toEpochMilli() + "|" + ruleBreakdownJson;
    }

    public static String hash(long sequenceNum, long transactionId, Decision decision, int riskScore,
                              Instant loggedAt, String ruleBreakdownJson, String prevHash) {
        return HashUtils.sha256Hex(payload(sequenceNum, transactionId, decision, riskScore, loggedAt,
                ruleBreakdownJson) + prevHash);
    }

    public static String recompute(AuditLog entry) {
        return hash(entry.getSequenceNum(), entry.getTransactionId(), entry.getDecision(), entry.getRiskScore(),
                entry.getLoggedAt(), entry.getRuleBreakdownJson(), entry.getPrevHash());
    }
}

package com.txrisk.web.dto;

import java.time.Instant;

import com.txrisk.common.Tsid;
import com.txrisk.domain.AuditLog;
import com.txrisk.domain.Decision;

public record AuditEntryView(
        String id,
        long sequenceNum,
        String transactionId,
        Decision decision,
        int riskScore,
        String prevHash,
        String currentHash,
        Instant loggedAt) {

    public static AuditEntryView from(AuditLog log) {
        return new AuditEntryView(Tsid.encode(log.getId()), log.getSequenceNum(), Tsid.encode(log.getTransactionId()),
                log.getDecision(), log.getRiskScore(), log.getPrevHash(), log.getCurrentHash(), log.getLoggedAt());
    }
}

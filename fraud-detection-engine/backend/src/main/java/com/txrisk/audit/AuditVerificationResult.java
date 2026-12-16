package com.txrisk.audit;

import java.time.Instant;

public record AuditVerificationResult(
        boolean valid,
        long entriesVerified,
        long chainLength,
        String headHash,
        Long brokenAtSequence,
        String brokenTransactionId,
        String reason,
        String expectedHash,
        String actualHash,
        double elapsedMs,
        Instant verifiedAt) {
}

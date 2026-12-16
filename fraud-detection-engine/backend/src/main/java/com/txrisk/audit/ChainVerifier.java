package com.txrisk.audit;

import com.txrisk.common.HashUtils;
import com.txrisk.domain.AuditLog;

/**
 * Streaming verifier: feed entries in ascending sequence order. Detects sequence gaps, broken
 * prev_hash links and rows whose content no longer matches their stored hash.
 */
public final class ChainVerifier {

    private long expectedSequence = 1;
    private String expectedPrevHash = HashUtils.GENESIS_HASH;
    private long verified;
    private Failure failure;

    public record Failure(long sequenceNum, long transactionId, String reason, String expectedHash,
                          String actualHash) {
    }

    /** @return {@code false} once the first inconsistency has been found */
    public boolean accept(AuditLog entry) {
        if (failure != null) {
            return false;
        }
        if (entry.getSequenceNum() != expectedSequence) {
            failure = new Failure(entry.getSequenceNum(), entry.getTransactionId(),
                    "Sequence gap: expected #" + expectedSequence + " but found #" + entry.getSequenceNum()
                            + " (entry deleted or re-ordered)", null, null);
            return false;
        }
        if (!expectedPrevHash.equals(entry.getPrevHash())) {
            failure = new Failure(entry.getSequenceNum(), entry.getTransactionId(),
                    "Broken link: prev_hash does not match the current_hash of entry #" + (expectedSequence - 1),
                    expectedPrevHash, entry.getPrevHash());
            return false;
        }
        String recomputed = AuditHasher.recompute(entry);
        if (!recomputed.equals(entry.getCurrentHash())) {
            failure = new Failure(entry.getSequenceNum(), entry.getTransactionId(),
                    "Tampered content: recomputed SHA-256 does not match the stored current_hash",
                    recomputed, entry.getCurrentHash());
            return false;
        }
        expectedPrevHash = entry.getCurrentHash();
        expectedSequence++;
        verified++;
        return true;
    }

    public boolean isValid() {
        return failure == null;
    }

    public long verifiedCount() {
        return verified;
    }

    public String headHash() {
        return expectedPrevHash;
    }

    public Failure failure() {
        return failure;
    }
}

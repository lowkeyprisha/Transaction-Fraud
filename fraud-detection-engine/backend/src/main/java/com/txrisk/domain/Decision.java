package com.txrisk.domain;

public enum Decision {
    APPROVE,
    REVIEW,
    BLOCK;

    public static final int REVIEW_THRESHOLD = 40;
    public static final int BLOCK_THRESHOLD = 70;

    /** 0-39 APPROVE, 40-69 REVIEW, 70-100 BLOCK. */
    public static Decision fromScore(int score) {
        if (score >= BLOCK_THRESHOLD) {
            return BLOCK;
        }
        if (score >= REVIEW_THRESHOLD) {
            return REVIEW;
        }
        return APPROVE;
    }

    public boolean isFlagged() {
        return this != APPROVE;
    }
}

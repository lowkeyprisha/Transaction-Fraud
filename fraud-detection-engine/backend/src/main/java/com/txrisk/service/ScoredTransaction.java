package com.txrisk.service;

import com.txrisk.domain.Transaction;
import com.txrisk.engine.ScoringResult;

/** A transaction with its verdict and the exact rule-breakdown JSON that will be hashed into the ledger. */
public record ScoredTransaction(Transaction transaction, ScoringResult result, String breakdownJson) {
}

package com.txrisk.query;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

import com.txrisk.domain.Decision;

/** Lightweight row projection used by the flagged queue and alert feeds. */
public record TransactionSummary(
        String id,
        String accountId,
        String merchantId,
        String merchantCategory,
        BigDecimal amount,
        String currency,
        String countryCode,
        Instant createdAt,
        int riskScore,
        Decision decision,
        List<String> triggeredRules) {
}

package com.txrisk.web.dto;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

import com.txrisk.domain.Decision;
import com.txrisk.engine.RuleResult;

public record ScoreResponse(
        String transactionId,
        String accountId,
        String merchantId,
        String merchantCategory,
        BigDecimal amount,
        String currency,
        String countryCode,
        double latitude,
        double longitude,
        Instant createdAt,
        int riskScore,
        Decision decision,
        boolean flagged,
        List<String> triggeredRules,
        List<RuleResult> rules,
        AuditEntryView audit,
        double processingTimeMs) {
}

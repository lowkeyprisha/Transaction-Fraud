package com.txrisk.web.dto;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

import com.txrisk.domain.Decision;
import com.txrisk.engine.RuleResult;

public record TransactionDetail(
        String id,
        String accountId,
        String merchantId,
        String merchantCategory,
        BigDecimal amount,
        String currency,
        double latitude,
        double longitude,
        String countryCode,
        String ipAddress,
        String deviceId,
        Instant createdAt,
        int riskScore,
        Decision decision,
        boolean flagged,
        List<String> triggeredRules,
        List<RuleResult> rules,
        AuditEntryView audit,
        boolean auditVerified,
        double queryTimeMs) {
}

package com.txrisk.service;

import java.util.List;

import org.springframework.stereotype.Component;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.txrisk.domain.Transaction;
import com.txrisk.engine.RuleResult;
import com.txrisk.engine.ScoringResult;

/**
 * Serialises the per-rule breakdown that is stored (byte-for-byte) in {@code audit_logs} and covered
 * by the SHA-256 hash. Uses a private mapper so that global Jackson settings can never change the
 * bytes of future ledger entries.
 */
@Component
public class BreakdownSerializer {

    private final ObjectMapper mapper = new ObjectMapper()
            .configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false);

    public record AuditBreakdown(
            String accountId,
            String merchantId,
            String merchantCategory,
            String amount,
            String currency,
            String countryCode,
            String createdAt,
            int score,
            String decision,
            List<RuleResult> rules) {
    }

    public String toJson(Transaction tx, ScoringResult result) {
        AuditBreakdown breakdown = new AuditBreakdown(
                tx.getAccountId(),
                tx.getMerchantId(),
                tx.getMerchantCategory(),
                tx.getAmount().toPlainString(),
                tx.getCurrency(),
                tx.getCountryCode(),
                tx.getCreatedAt().toString(),
                result.score(),
                result.decision().name(),
                compact(result.results()));
        try {
            return mapper.writeValueAsString(breakdown);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Could not serialise rule breakdown", e);
        }
    }

    /**
     * Evidence maps are kept only for rules that fired; passing rules keep their explanation. This
     * roughly halves the ledger row size, which matters at 100K+ rows per run.
     */
    private static List<RuleResult> compact(List<RuleResult> results) {
        return results.stream()
                .map(r -> r.triggered() || r.details().isEmpty() ? r
                        : new RuleResult(r.rule(), r.enabled(), false, r.severity(), r.score(), r.explanation(),
                        java.util.Map.of()))
                .toList();
    }

    public List<RuleResult> parseRules(String json) {
        try {
            AuditBreakdown breakdown = mapper.readValue(json, new TypeReference<AuditBreakdown>() {
            });
            return breakdown.rules() == null ? List.of() : breakdown.rules();
        } catch (JsonProcessingException e) {
            return List.of();
        }
    }
}

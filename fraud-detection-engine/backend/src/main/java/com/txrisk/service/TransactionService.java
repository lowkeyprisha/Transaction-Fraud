package com.txrisk.service;

import java.math.RoundingMode;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.txrisk.audit.AuditChainService;
import com.txrisk.common.Tsid;
import com.txrisk.domain.AuditLog;
import com.txrisk.domain.Transaction;
import com.txrisk.engine.RiskScoringEngine;
import com.txrisk.engine.ScoringResult;
import com.txrisk.query.FlaggedFilter;
import com.txrisk.query.FlaggedPage;
import com.txrisk.query.TransactionQueryRepository;
import com.txrisk.repository.AuditLogRepository;
import com.txrisk.repository.TransactionRepository;
import com.txrisk.web.ApiException;
import com.txrisk.web.dto.AuditEntryView;
import com.txrisk.web.dto.ScoreRequest;
import com.txrisk.web.dto.ScoreResponse;
import com.txrisk.web.dto.TransactionDetail;

@Service
public class TransactionService {

    private final RiskScoringEngine engine;
    private final ScoredTransactionWriter writer;
    private final BreakdownSerializer serializer;
    private final TransactionRepository transactionRepository;
    private final AuditLogRepository auditLogRepository;
    private final TransactionQueryRepository queryRepository;
    private final AuditChainService auditChain;
    private final Tsid tsid;

    public TransactionService(RiskScoringEngine engine, ScoredTransactionWriter writer, BreakdownSerializer serializer,
                              TransactionRepository transactionRepository, AuditLogRepository auditLogRepository,
                              TransactionQueryRepository queryRepository, AuditChainService auditChain, Tsid tsid) {
        this.engine = engine;
        this.writer = writer;
        this.serializer = serializer;
        this.transactionRepository = transactionRepository;
        this.auditLogRepository = auditLogRepository;
        this.queryRepository = queryRepository;
        this.auditChain = auditChain;
        this.tsid = tsid;
    }

    /** Scores, persists and audit-logs a single transaction in real time. */
    public ScoreResponse score(ScoreRequest request) {
        long start = System.nanoTime();
        Instant createdAt = (request.createdAt() != null ? request.createdAt() : Instant.now())
                .truncatedTo(ChronoUnit.MILLIS);
        Transaction tx = new Transaction(
                tsid.next(),
                request.accountId().trim().toUpperCase(Locale.ROOT),
                request.merchantId().trim().toUpperCase(Locale.ROOT),
                request.merchantCategory().trim().toUpperCase(Locale.ROOT),
                request.amount().setScale(2, RoundingMode.HALF_UP),
                request.currency().toUpperCase(Locale.ROOT),
                request.latitude(),
                request.longitude(),
                request.countryCode().toUpperCase(Locale.ROOT),
                request.ipAddress(),
                request.deviceId(),
                createdAt);

        ScoringResult result = engine.score(tx, true);
        tx.applyScore(result.score(), result.decision(), result.triggeredRulesCsv());
        String breakdown = serializer.toJson(tx, result);
        AuditLog entry = writer.persist(List.of(new ScoredTransaction(tx, result, breakdown))).get(0);
        double elapsedMs = Math.round((System.nanoTime() - start) / 10_000.0) / 100.0;

        return new ScoreResponse(Tsid.encode(tx.getId()), tx.getAccountId(), tx.getMerchantId(),
                tx.getMerchantCategory(), tx.getAmount(), tx.getCurrency(), tx.getCountryCode(), tx.getLatitude(),
                tx.getLongitude(), tx.getCreatedAt(), result.score(), result.decision(), result.decision().isFlagged(),
                result.triggeredRules(), result.results(), AuditEntryView.from(entry), elapsedMs);
    }

    public FlaggedPage flagged(FlaggedFilter filter, boolean explain) {
        return queryRepository.findFlagged(filter, explain);
    }

    @Transactional(readOnly = true)
    public TransactionDetail detail(String id) {
        if (!Tsid.isValid(id)) {
            throw ApiException.badRequest("Invalid transaction id: " + id);
        }
        long start = System.nanoTime();
        long txId = Tsid.decode(id);
        Transaction tx = transactionRepository.findById(txId)
                .orElseThrow(() -> ApiException.notFound("Transaction not found: " + id));
        AuditLog entry = auditLogRepository.findFirstByTransactionIdOrderBySequenceNumDesc(txId).orElse(null);
        double elapsedMs = Math.round((System.nanoTime() - start) / 10_000.0) / 100.0;
        boolean verified = entry != null && auditChain.verifyEntry(entry);
        List<String> triggered = tx.getTriggeredRules() == null || tx.getTriggeredRules().isBlank()
                ? List.of() : Arrays.asList(tx.getTriggeredRules().split(","));
        return new TransactionDetail(id, tx.getAccountId(), tx.getMerchantId(), tx.getMerchantCategory(),
                tx.getAmount(), tx.getCurrency(), tx.getLatitude(), tx.getLongitude(), tx.getCountryCode(),
                tx.getIpAddress(), tx.getDeviceId(), tx.getCreatedAt(), tx.getRiskScore(), tx.getDecision(),
                tx.isFlagged(), triggered, entry == null ? List.of() : serializer.parseRules(entry.getRuleBreakdownJson()),
                entry == null ? null : AuditEntryView.from(entry), verified, elapsedMs);
    }
}

package com.txrisk.service;

import java.util.List;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.txrisk.audit.AuditChainService;
import com.txrisk.audit.AuditVerificationResult;
import com.txrisk.common.Tsid;
import com.txrisk.domain.Decision;
import com.txrisk.web.dto.AuditEntryView;
import com.txrisk.web.dto.AuditPage;

@Service
public class AuditQueryService {

    private final JdbcTemplate jdbc;
    private final AuditChainService auditChain;

    public AuditQueryService(JdbcTemplate jdbc, AuditChainService auditChain) {
        this.jdbc = jdbc;
        this.auditChain = auditChain;
    }

    /**
     * Newest-first page of the ledger, served by {@code idx_audit_seq}. Sequence numbers are gap-free
     * from 1, so the total count is simply the head sequence (no COUNT(*) scan) and a page is a keyset
     * range seek ({@code sequence_num <= head - page * size}) instead of an OFFSET that would walk every
     * newer entry: page 12,000 costs the same as page 0.
     */
    @Transactional(readOnly = true)
    public AuditPage page(int page, int size) {
        int safeSize = Math.max(1, Math.min(200, size));
        int safePage = Math.max(0, page);
        long start = System.nanoTime();
        long total = auditChain.currentLength();
        List<AuditEntryView> rows = jdbc.query(
                "SELECT id, sequence_num, transaction_id, decision, risk_score, prev_hash, current_hash, logged_at "
                        + "FROM audit_logs WHERE sequence_num <= ? ORDER BY sequence_num DESC LIMIT ?",
                (rs, i) -> new AuditEntryView(
                        Tsid.encode(rs.getLong("id")),
                        rs.getLong("sequence_num"),
                        Tsid.encode(rs.getLong("transaction_id")),
                        Decision.valueOf(rs.getString("decision")),
                        rs.getInt("risk_score"),
                        rs.getString("prev_hash"),
                        rs.getString("current_hash"),
                        rs.getTimestamp("logged_at").toInstant()),
                total - (long) safePage * safeSize, safeSize);
        double elapsedMs = Math.round((System.nanoTime() - start) / 10_000.0) / 100.0;
        int totalPages = (int) Math.ceil(total / (double) safeSize);
        return new AuditPage(rows, safePage, safeSize, total, totalPages, auditChain.headHash(), elapsedMs);
    }

    public AuditVerificationResult verify() {
        return auditChain.verifyChain();
    }
}

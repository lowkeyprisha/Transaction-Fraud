package com.txrisk.repository;

import java.util.Optional;

import org.springframework.data.repository.Repository;

import com.txrisk.domain.AuditLog;

/**
 * Read-only repository: it deliberately extends the bare {@link Repository} marker so that no
 * save/update/delete method exists anywhere in the code base. New ledger entries are appended
 * exclusively by {@link com.txrisk.audit.AuditChainService}.
 */
public interface AuditLogRepository extends Repository<AuditLog, Long> {

    Optional<AuditLog> findFirstByTransactionIdOrderBySequenceNumDesc(long transactionId);

    Optional<AuditLog> findBySequenceNum(long sequenceNum);

    long count();
}

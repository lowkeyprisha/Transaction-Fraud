package com.txrisk.repository;

import org.springframework.data.jpa.repository.JpaRepository;

import com.txrisk.domain.Transaction;

public interface TransactionRepository extends JpaRepository<Transaction, Long> {
}

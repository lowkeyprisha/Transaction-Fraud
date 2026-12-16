package com.txrisk.repository;

import org.springframework.data.jpa.repository.JpaRepository;

import com.txrisk.domain.RuleConfig;

public interface RuleConfigRepository extends JpaRepository<RuleConfig, String> {
}

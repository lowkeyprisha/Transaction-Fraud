package com.txrisk.engine;

import java.util.Map;

import com.txrisk.domain.RuleConfig;
import com.txrisk.domain.Transaction;

/**
 * Strategy interface for a pluggable fraud rule. Implementations are stateless: everything they
 * need about the account's history arrives in the {@link AccountContext} snapshot, and all tunables
 * arrive in the live {@link RuleConfig}. The engine applies the configured weight to the returned
 * severity, so a rule only answers "did it fire, and how strongly (0..1)?".
 */
public interface FraudRule {

    /** Stable identifier, also the primary key in {@code rule_configs}. */
    String name();

    String displayName();

    String description();

    int defaultWeight();

    /** Default thresholds; also defines the set of keys that may be tuned at runtime. */
    Map<String, Object> defaultThresholds();

    RuleResult evaluate(Transaction tx, AccountContext ctx, RuleConfig config);
}

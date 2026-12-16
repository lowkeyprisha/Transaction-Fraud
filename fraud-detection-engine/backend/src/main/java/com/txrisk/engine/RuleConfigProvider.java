package com.txrisk.engine;

import com.txrisk.domain.RuleConfig;

/** Source of the live configuration for each rule (backed by MySQL + an in-memory snapshot). */
public interface RuleConfigProvider {

    /** Returns the current snapshot for the rule, or {@code null} if it is unknown. */
    RuleConfig get(String ruleName);
}

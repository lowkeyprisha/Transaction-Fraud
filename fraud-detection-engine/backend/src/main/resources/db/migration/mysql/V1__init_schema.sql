-- =====================================================================================
-- Fraud Detection Engine - core schema (MySQL 8)
--
-- Primary keys are application-assigned 64-bit TSIDs (time-sorted IDs), never
-- AUTO_INCREMENT. With GenerationType.IDENTITY Hibernate must execute every INSERT
-- immediately to read back the generated key, which silently disables JDBC batching.
-- Assigned IDs let Hibernate queue 1,000 INSERTs per batch, and Connector/J
-- (rewriteBatchedStatements=true) rewrites each batch into a single multi-row INSERT.
-- =====================================================================================

CREATE TABLE transactions (
    id                BIGINT        NOT NULL,
    account_id        VARCHAR(32)   NOT NULL,
    merchant_id       VARCHAR(32)   NOT NULL,
    merchant_category VARCHAR(32)   NOT NULL,
    amount            DECIMAL(14,2) NOT NULL,
    currency          CHAR(3)       NOT NULL,
    latitude          DOUBLE        NOT NULL,
    longitude         DOUBLE        NOT NULL,
    country_code      CHAR(2)       NOT NULL,
    ip_address        VARCHAR(45)   NULL,
    device_id         VARCHAR(64)   NULL,
    created_at        DATETIME(3)   NOT NULL,
    risk_score        SMALLINT      NOT NULL,
    decision          VARCHAR(8)    NOT NULL,
    is_flagged        BOOLEAN       NOT NULL,
    triggered_rules   VARCHAR(255)  NOT NULL DEFAULT '',
    PRIMARY KEY (id),
    -- Flagged queue, newest first: WHERE is_flagged = 1 ORDER BY created_at DESC LIMIT n.
    -- triggered_rules is a trailing (covering) column: the rule filter (LIKE '%RULE%') is then checked
    -- on index entries via index condition pushdown, and the page COUNT(*) never touches the
    -- clustered index. Without it, a rule-filtered count costs one row lookup per flagged row.
    INDEX idx_flagged_created (is_flagged, created_at DESC, triggered_rules),
    -- Decision tier sorted by severity: WHERE decision = ? AND risk_score >= ? ORDER BY risk_score DESC, created_at DESC
    INDEX idx_decision_score (decision, risk_score DESC, created_at DESC),
    -- Per-account timeline + engine state hydration: WHERE account_id = ? ORDER BY created_at DESC
    INDEX idx_account_created (account_id, created_at DESC)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;

-- Hash-chained, append-only audit ledger.
-- rule_breakdown_json is TEXT on purpose: MySQL's JSON type normalises documents (key order,
-- whitespace), which would change the exact bytes that were hashed and break verification.
CREATE TABLE audit_logs (
    id                  BIGINT      NOT NULL,
    sequence_num        BIGINT      NOT NULL,
    transaction_id      BIGINT      NOT NULL,
    decision            VARCHAR(8)  NOT NULL,
    risk_score          SMALLINT    NOT NULL,
    rule_breakdown_json TEXT        NOT NULL,
    prev_hash           CHAR(64)    NOT NULL,
    current_hash        CHAR(64)    NOT NULL,
    logged_at           DATETIME(3) NOT NULL,
    PRIMARY KEY (id),
    INDEX idx_audit_tx (transaction_id),
    -- UNIQUE: one entry per position, so the chain can never fork.
    UNIQUE INDEX idx_audit_seq (sequence_num DESC)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;

CREATE TABLE rule_configs (
    rule_name      VARCHAR(64)  NOT NULL,
    enabled        BOOLEAN      NOT NULL,
    weight         INT          NOT NULL,
    threshold_json JSON         NOT NULL,
    description    VARCHAR(512) NOT NULL,
    updated_at     DATETIME(3)  NOT NULL,
    version        BIGINT       NOT NULL DEFAULT 0,
    PRIMARY KEY (rule_name)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;

CREATE TABLE benchmark_runs (
    id                    BIGINT      NOT NULL,
    job_id                VARCHAR(36) NOT NULL,
    started_at            DATETIME(3) NOT NULL,
    completed_at          DATETIME(3) NOT NULL,
    total_transactions    INT         NOT NULL,
    elapsed_ms            BIGINT      NOT NULL,
    throughput_tx_per_sec DOUBLE      NOT NULL,
    flagged_count         INT         NOT NULL,
    p95_query_latency_ms  DOUBLE      NOT NULL,
    sla_passed            BOOLEAN     NOT NULL,
    report_json           TEXT        NOT NULL,
    PRIMARY KEY (id),
    INDEX idx_bench_completed (completed_at DESC)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;

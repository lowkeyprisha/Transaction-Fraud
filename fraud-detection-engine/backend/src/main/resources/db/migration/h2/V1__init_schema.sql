-- H2 (MySQL compatibility mode) mirror of the MySQL schema, used by the automated test suite.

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
    created_at        TIMESTAMP(3)  NOT NULL,
    risk_score        SMALLINT      NOT NULL,
    decision          VARCHAR(8)    NOT NULL,
    is_flagged        BOOLEAN       NOT NULL,
    triggered_rules   VARCHAR(255)  NOT NULL DEFAULT '',
    PRIMARY KEY (id)
);
CREATE INDEX idx_flagged_created ON transactions (is_flagged, created_at DESC, triggered_rules);
CREATE INDEX idx_decision_score ON transactions (decision, risk_score DESC, created_at DESC);
CREATE INDEX idx_account_created ON transactions (account_id, created_at DESC);

CREATE TABLE audit_logs (
    id                  BIGINT         NOT NULL,
    sequence_num        BIGINT         NOT NULL,
    transaction_id      BIGINT         NOT NULL,
    decision            VARCHAR(8)     NOT NULL,
    risk_score          SMALLINT       NOT NULL,
    rule_breakdown_json VARCHAR(65535) NOT NULL,
    prev_hash           CHAR(64)       NOT NULL,
    current_hash        CHAR(64)       NOT NULL,
    logged_at           TIMESTAMP(3)   NOT NULL,
    PRIMARY KEY (id)
);
CREATE INDEX idx_audit_tx ON audit_logs (transaction_id);
CREATE UNIQUE INDEX idx_audit_seq ON audit_logs (sequence_num DESC);

CREATE TABLE rule_configs (
    rule_name      VARCHAR(64)   NOT NULL,
    enabled        BOOLEAN       NOT NULL,
    weight         INT           NOT NULL,
    threshold_json VARCHAR(4096) NOT NULL,
    description    VARCHAR(512)  NOT NULL,
    updated_at     TIMESTAMP(3)  NOT NULL,
    version        BIGINT        NOT NULL DEFAULT 0,
    PRIMARY KEY (rule_name)
);

CREATE TABLE benchmark_runs (
    id                    BIGINT         NOT NULL,
    job_id                VARCHAR(36)    NOT NULL,
    started_at            TIMESTAMP(3)   NOT NULL,
    completed_at          TIMESTAMP(3)   NOT NULL,
    total_transactions    INT            NOT NULL,
    elapsed_ms            BIGINT         NOT NULL,
    throughput_tx_per_sec DOUBLE         NOT NULL,
    flagged_count         INT            NOT NULL,
    p95_query_latency_ms  DOUBLE         NOT NULL,
    sla_passed            BOOLEAN        NOT NULL,
    report_json           VARCHAR(65535) NOT NULL,
    PRIMARY KEY (id)
);
CREATE INDEX idx_bench_completed ON benchmark_runs (completed_at DESC);

-- Incrementally maintained rollups for the dashboard. They are upserted in the same database
-- transaction as every ingested chunk, so the analytics endpoint reads a few hundred rows instead
-- of scanning the whole transactions table (which grows by 100K rows per benchmark run).

CREATE TABLE stats_hourly (
    bucket_start DATETIME   NOT NULL,
    decision     VARCHAR(8) NOT NULL,
    tx_count     BIGINT     NOT NULL,
    score_sum    BIGINT     NOT NULL,
    PRIMARY KEY (bucket_start, decision)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;

CREATE TABLE stats_rule_hits (
    rule_name VARCHAR(64) NOT NULL,
    flagged   BOOLEAN     NOT NULL,
    hits      BIGINT      NOT NULL,
    PRIMARY KEY (rule_name, flagged)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;

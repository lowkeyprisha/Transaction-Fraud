CREATE TABLE stats_hourly (
    bucket_start TIMESTAMP  NOT NULL,
    decision     VARCHAR(8) NOT NULL,
    tx_count     BIGINT     NOT NULL,
    score_sum    BIGINT     NOT NULL,
    PRIMARY KEY (bucket_start, decision)
);

CREATE TABLE stats_rule_hits (
    rule_name VARCHAR(64) NOT NULL,
    flagged   BOOLEAN     NOT NULL,
    hits      BIGINT      NOT NULL,
    PRIMARY KEY (rule_name, flagged)
);

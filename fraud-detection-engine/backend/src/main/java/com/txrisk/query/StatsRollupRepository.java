package com.txrisk.query;

import java.sql.Timestamp;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import com.txrisk.engine.RuleResult;
import com.txrisk.service.ScoredTransaction;

import jakarta.annotation.PostConstruct;

/**
 * Maintains the {@code stats_hourly} and {@code stats_rule_hits} rollups. Each ingested chunk is
 * pre-aggregated in memory (a 2,000-row chunk collapses to a handful of rows) and upserted inside
 * the chunk's own database transaction, so rollups and detail rows can never disagree.
 */
@Repository
public class StatsRollupRepository {

    private static final Logger log = LoggerFactory.getLogger(StatsRollupRepository.class);

    private static final String UPSERT_HOURLY = "INSERT INTO stats_hourly (bucket_start, decision, tx_count, score_sum) "
            + "VALUES (?, ?, ?, ?) ON DUPLICATE KEY UPDATE tx_count = tx_count + VALUES(tx_count), "
            + "score_sum = score_sum + VALUES(score_sum)";
    private static final String UPSERT_RULE = "INSERT INTO stats_rule_hits (rule_name, flagged, hits) VALUES (?, ?, ?) "
            + "ON DUPLICATE KEY UPDATE hits = hits + VALUES(hits)";

    private final JdbcTemplate jdbc;
    private final TransactionTemplate tx;

    private record HourKey(Instant bucket, String decision) {
    }

    private record RuleKey(String rule, boolean flagged) {
    }

    public StatsRollupRepository(JdbcTemplate jdbc, PlatformTransactionManager transactionManager) {
        this.jdbc = jdbc;
        this.tx = new TransactionTemplate(transactionManager);
    }

    /** Must be called inside the transaction that persists {@code batch}. */
    public void apply(List<ScoredTransaction> batch) {
        Map<HourKey, long[]> hourly = new HashMap<>();
        Map<RuleKey, long[]> rules = new HashMap<>();
        for (ScoredTransaction scored : batch) {
            Instant bucket = scored.transaction().getCreatedAt().truncatedTo(ChronoUnit.HOURS);
            long[] h = hourly.computeIfAbsent(new HourKey(bucket, scored.result().decision().name()), k -> new long[2]);
            h[0]++;
            h[1] += scored.result().score();
            boolean flagged = scored.result().decision().isFlagged();
            for (RuleResult r : scored.result().results()) {
                if (r.triggered()) {
                    rules.computeIfAbsent(new RuleKey(r.rule(), flagged), k -> new long[1])[0]++;
                }
            }
        }
        List<Object[]> hourlyArgs = new ArrayList<>(hourly.size());
        hourly.forEach((k, v) -> hourlyArgs.add(new Object[]{Timestamp.from(k.bucket()), k.decision(), v[0], v[1]}));
        List<Object[]> ruleArgs = new ArrayList<>(rules.size());
        rules.forEach((k, v) -> ruleArgs.add(new Object[]{k.rule(), k.flagged(), v[0]}));
        if (!hourlyArgs.isEmpty()) {
            jdbc.batchUpdate(UPSERT_HOURLY, hourlyArgs);
        }
        if (!ruleArgs.isEmpty()) {
            jdbc.batchUpdate(UPSERT_RULE, ruleArgs);
        }
    }

    /**
     * Rebuilds the rollups from {@code transactions} when they are empty but transactions exist
     * (e.g. a database restored from a dump taken before the rollups existed).
     */
    @PostConstruct
    public void backfillIfEmpty() {
        tx.executeWithoutResult(status -> {
            Long rollupRows = jdbc.queryForObject("SELECT COUNT(*) FROM stats_hourly", Long.class);
            Boolean hasTransactions = jdbc.query("SELECT 1 FROM transactions LIMIT 1",
                    (org.springframework.jdbc.core.ResultSetExtractor<Boolean>) java.sql.ResultSet::next);
            if (rollupRows == null || rollupRows > 0 || !Boolean.TRUE.equals(hasTransactions)) {
                return;
            }
            log.info("Back-filling analytics rollups from the transactions table");
            List<Object[]> hourly = new ArrayList<>();
            jdbc.query("SELECT CAST(created_at AS DATE) AS d, HOUR(created_at) AS h, decision, COUNT(*) AS c, "
                    + "SUM(risk_score) AS s FROM transactions "
                    + "GROUP BY CAST(created_at AS DATE), HOUR(created_at), decision", rs -> {
                Instant bucket = rs.getDate("d").toLocalDate().atStartOfDay(java.time.ZoneOffset.UTC).toInstant()
                        .plus(rs.getInt("h"), ChronoUnit.HOURS);
                hourly.add(new Object[]{Timestamp.from(bucket), rs.getString("decision"), rs.getLong("c"),
                        rs.getLong("s")});
            });
            Map<RuleKey, long[]> rules = new HashMap<>();
            jdbc.query("SELECT triggered_rules, is_flagged, COUNT(*) AS c FROM transactions "
                    + "WHERE triggered_rules <> '' GROUP BY triggered_rules, is_flagged", rs -> {
                for (String rule : rs.getString("triggered_rules").split(",")) {
                    rules.computeIfAbsent(new RuleKey(rule, rs.getBoolean("is_flagged")), k -> new long[1])[0]
                            += rs.getLong("c");
                }
            });
            List<Object[]> ruleArgs = new ArrayList<>();
            rules.forEach((k, v) -> ruleArgs.add(new Object[]{k.rule(), k.flagged(), v[0]}));
            if (!hourly.isEmpty()) {
                jdbc.batchUpdate(UPSERT_HOURLY, hourly);
            }
            if (!ruleArgs.isEmpty()) {
                jdbc.batchUpdate(UPSERT_RULE, ruleArgs);
            }
        });
    }
}

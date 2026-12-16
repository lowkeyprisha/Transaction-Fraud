package com.txrisk.query;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import com.txrisk.common.Tsid;
import com.txrisk.domain.Decision;
import com.txrisk.domain.Transaction;
import com.txrisk.engine.AccountHistoryLoader;

/**
 * Hand-written, index-aligned SQL for the read hot paths. Each filter combination is shaped so that
 * MySQL can satisfy WHERE + ORDER BY from one composite index without a full scan:
 *
 * <pre>
 *  default queue          WHERE is_flagged = 1               ORDER BY created_at DESC  -> idx_flagged_created
 *  decision (+minScore)   WHERE decision = ? AND risk_score>=? ORDER BY risk_score DESC -> idx_decision_score
 *  account drill-down     WHERE account_id = ? AND is_flagged ORDER BY created_at DESC -> idx_account_created
 * </pre>
 */
@Repository
@Transactional(readOnly = true)
public class TransactionQueryRepository implements AccountHistoryLoader {

    private static final String SUMMARY_COLUMNS = "id, account_id, merchant_id, merchant_category, amount, currency, "
            + "country_code, created_at, risk_score, decision, triggered_rules";

    private static final String FULL_COLUMNS = "id, account_id, merchant_id, merchant_category, amount, currency, "
            + "latitude, longitude, country_code, ip_address, device_id, created_at, risk_score, decision, "
            + "triggered_rules";

    private static final RowMapper<TransactionSummary> SUMMARY_MAPPER = TransactionQueryRepository::mapSummary;

    private final NamedParameterJdbcTemplate jdbc;
    private final QueryLatencyRecorder latencyRecorder;

    public TransactionQueryRepository(NamedParameterJdbcTemplate jdbc, QueryLatencyRecorder latencyRecorder) {
        this.jdbc = jdbc;
        this.latencyRecorder = latencyRecorder;
    }

    public FlaggedPage findFlagged(FlaggedFilter filter, boolean explain) {
        MapSqlParameterSource params = new MapSqlParameterSource();
        StringBuilder where = new StringBuilder(" WHERE ");
        String accessPath;

        if (filter.accountId() != null) {
            where.append("account_id = :accountId AND is_flagged = TRUE");
            params.addValue("accountId", filter.accountId());
            accessPath = "idx_account_created";
            if (filter.decision() != null) {
                where.append(" AND decision = :decision");
                params.addValue("decision", filter.decision().name());
            }
        } else if (filter.decision() != null) {
            where.append("decision = :decision");
            params.addValue("decision", filter.decision().name());
            accessPath = filter.sort() == FlaggedFilter.Sort.SCORE || filter.minScore() != null
                    ? "idx_decision_score" : "idx_decision_score (filter) + sort";
        } else {
            where.append("is_flagged = TRUE");
            accessPath = filter.sort() == FlaggedFilter.Sort.RECENT
                    ? "idx_flagged_created" : "idx_flagged_created (filter) + sort";
        }
        if (filter.minScore() != null) {
            where.append(" AND risk_score >= :minScore");
            params.addValue("minScore", filter.minScore());
        }
        if (filter.rule() != null) {
            where.append(" AND triggered_rules LIKE :rule");
            params.addValue("rule", "%" + filter.rule().toUpperCase(Locale.ROOT) + "%");
        }
        if (filter.search() != null) {
            String term = filter.search();
            if (Tsid.isValid(term)) {
                where.append(" AND id = :id");
                params.addValue("id", Tsid.decode(term));
            } else {
                where.append(" AND (account_id LIKE :term OR merchant_id LIKE :term)");
                params.addValue("term", escapeLike(term.toUpperCase(Locale.ROOT)) + "%");
            }
        }
        String orderBy = filter.sort() == FlaggedFilter.Sort.SCORE
                ? " ORDER BY risk_score DESC, created_at DESC"
                : " ORDER BY created_at DESC";

        params.addValue("limit", filter.size());
        params.addValue("offset", (long) filter.page() * filter.size());
        String pageSql = "SELECT " + SUMMARY_COLUMNS + " FROM transactions" + where + orderBy
                + " LIMIT :limit OFFSET :offset";
        String countSql = "SELECT COUNT(*) FROM transactions" + where;

        long start = System.nanoTime();
        List<TransactionSummary> rows = jdbc.query(pageSql, params, SUMMARY_MAPPER);
        Long total = jdbc.queryForObject(countSql, params, Long.class);
        double elapsedMs = (System.nanoTime() - start) / 1_000_000.0;
        latencyRecorder.record(elapsedMs);

        String explainedKey = explain ? explainKey(pageSql, params) : null;
        long totalElements = total == null ? 0 : total;
        int totalPages = (int) Math.ceil(totalElements / (double) filter.size());
        return new FlaggedPage(rows, filter.page(), filter.size(), totalElements, totalPages,
                Math.round(elapsedMs * 100.0) / 100.0, accessPath, explainedKey);
    }

    /** Most recent transactions of an account, newest first (idx_account_created). */
    @Override
    public List<Transaction> loadRecent(String accountId, int limit) {
        MapSqlParameterSource params = new MapSqlParameterSource()
                .addValue("accountId", accountId)
                .addValue("limit", limit);
        return jdbc.query("SELECT " + FULL_COLUMNS + " FROM transactions WHERE account_id = :accountId "
                + "ORDER BY created_at DESC LIMIT :limit", params, TransactionQueryRepository::mapFull);
    }

    public List<TransactionSummary> findAccountTimeline(String accountId, int limit) {
        MapSqlParameterSource params = new MapSqlParameterSource()
                .addValue("accountId", accountId)
                .addValue("limit", limit);
        return jdbc.query("SELECT " + SUMMARY_COLUMNS + " FROM transactions WHERE account_id = :accountId "
                + "ORDER BY created_at DESC LIMIT :limit", params, SUMMARY_MAPPER);
    }

    private String explainKey(String sql, MapSqlParameterSource params) {
        try {
            List<String> keys = jdbc.query("EXPLAIN " + sql, params, (rs, i) -> {
                try {
                    return rs.getString("key");
                } catch (SQLException noKeyColumn) {
                    String plan = rs.getString(1); // H2 returns the plan text in a single column
                    return plan == null ? null : plan.replaceAll("\\s+", " ");
                }
            });
            return keys.isEmpty() ? null : keys.get(0);
        } catch (RuntimeException e) {
            return null;
        }
    }

    private static String escapeLike(String value) {
        return value.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
    }

    static TransactionSummary mapSummary(ResultSet rs, int rowNum) throws SQLException {
        String rules = rs.getString("triggered_rules");
        return new TransactionSummary(
                Tsid.encode(rs.getLong("id")),
                rs.getString("account_id"),
                rs.getString("merchant_id"),
                rs.getString("merchant_category"),
                rs.getBigDecimal("amount"),
                rs.getString("currency"),
                rs.getString("country_code"),
                rs.getTimestamp("created_at").toInstant(),
                rs.getInt("risk_score"),
                Decision.valueOf(rs.getString("decision")),
                rules == null || rules.isBlank() ? List.of() : Arrays.asList(rules.split(",")));
    }

    static Transaction mapFull(ResultSet rs, int rowNum) throws SQLException {
        Transaction tx = new Transaction(
                rs.getLong("id"),
                rs.getString("account_id"),
                rs.getString("merchant_id"),
                rs.getString("merchant_category"),
                rs.getBigDecimal("amount"),
                rs.getString("currency"),
                rs.getDouble("latitude"),
                rs.getDouble("longitude"),
                rs.getString("country_code"),
                rs.getString("ip_address"),
                rs.getString("device_id"),
                rs.getTimestamp("created_at").toInstant());
        tx.applyScore(rs.getInt("risk_score"), Decision.valueOf(rs.getString("decision")),
                rs.getString("triggered_rules"));
        return tx;
    }
}

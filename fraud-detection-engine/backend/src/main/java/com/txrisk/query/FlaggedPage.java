package com.txrisk.query;

import java.util.List;

/**
 * A page of flagged transactions plus the measured database time.
 *
 * @param queryTimeMs  wall-clock time of the page query + count query against MySQL
 * @param accessPath   index the query shape is designed for
 * @param explainedKey index MySQL actually chose (EXPLAIN), present only when requested
 */
public record FlaggedPage(
        List<TransactionSummary> content,
        int page,
        int size,
        long totalElements,
        int totalPages,
        double queryTimeMs,
        String accessPath,
        String explainedKey) {
}

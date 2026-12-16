package com.txrisk.query;

import com.txrisk.domain.Decision;

/**
 * Filters for the flagged-transaction queue. Every combination is served by one of the three
 * composite indexes on {@code transactions}.
 */
public record FlaggedFilter(
        Decision decision,
        Integer minScore,
        String rule,
        String accountId,
        String search,
        Sort sort,
        int page,
        int size) {

    public enum Sort { RECENT, SCORE }

    public FlaggedFilter {
        page = Math.max(0, page);
        size = Math.max(1, Math.min(200, size));
        sort = sort == null ? Sort.RECENT : sort;
        rule = blankToNull(rule);
        accountId = blankToNull(accountId);
        if (accountId != null) {
            accountId = accountId.toUpperCase(java.util.Locale.ROOT); // ids are normalised on ingest
        }
        search = blankToNull(search);
    }

    public static FlaggedFilter recent(int page, int size) {
        return new FlaggedFilter(null, null, null, null, null, Sort.RECENT, page, size);
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }
}

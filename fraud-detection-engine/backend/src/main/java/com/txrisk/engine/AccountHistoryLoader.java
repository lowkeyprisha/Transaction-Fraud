package com.txrisk.engine;

import java.util.List;

import com.txrisk.domain.Transaction;

/** Loads an account's most recent scored transactions (newest first) to re-hydrate evicted state. */
public interface AccountHistoryLoader {

    List<Transaction> loadRecent(String accountId, int limit);
}

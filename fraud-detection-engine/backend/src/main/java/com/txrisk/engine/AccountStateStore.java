package com.txrisk.engine;

import java.math.RoundingMode;
import java.time.Instant;
import java.util.List;
import java.util.function.Function;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import com.txrisk.config.EngineProperties;
import com.txrisk.domain.Transaction;

/**
 * In-memory sliding-window state for every active account, backed by Caffeine.
 *
 * <p>Two caches give O(1) lookups during high-throughput bursts:
 * <ul>
 *   <li>{@code accounts}: accountId -> {@link AccountState} (velocity window, amount baseline,
 *       last trusted location);</li>
 *   <li>{@code fingerprints}: "account|merchant|amount" -> last event time, for duplicate detection.</li>
 * </ul>
 * Windows are evaluated in event time (the transaction's own {@code createdAt}), so replayed or
 * synthetic streams behave exactly like live traffic. Evicted accounts are transparently re-hydrated
 * from MySQL ({@code idx_account_created}) when {@code hydrate} is requested.
 */
@Component
public class AccountStateStore {

    private static final Logger log = LoggerFactory.getLogger(AccountStateStore.class);

    private final Cache<String, AccountState> accounts;
    private final Cache<String, Long> fingerprints;
    private final int historySize;
    private final long maxLookbackMillis;
    private final ObjectProvider<AccountHistoryLoader> historyLoader;

    public AccountStateStore(EngineProperties properties, ObjectProvider<AccountHistoryLoader> historyLoader) {
        EngineProperties.State cfg = properties.state();
        this.historySize = cfg.historyWindowSize();
        this.maxLookbackMillis = cfg.maxLookback().toMillis();
        this.historyLoader = historyLoader;
        this.accounts = Caffeine.newBuilder()
                .maximumSize(cfg.maxAccounts())
                .expireAfterAccess(cfg.accountIdleExpiry())
                .recordStats()
                .build();
        this.fingerprints = Caffeine.newBuilder()
                .maximumSize(cfg.duplicateFingerprintCapacity())
                .expireAfterWrite(cfg.maxLookback())
                .build();
    }

    /**
     * Atomically (per account) snapshots the account state, scores the transaction against it and
     * folds the transaction back into the state.
     */
    public ScoringResult scoreWithState(Transaction tx, boolean hydrate,
                                        Function<AccountContext, ScoringResult> scorer) {
        AccountState state = accounts.get(tx.getAccountId(),
                id -> hydrate ? hydrate(id) : new AccountState(historySize));
        String fingerprint = fingerprint(tx);
        synchronized (state) {
            Long lastSeen = fingerprints.getIfPresent(fingerprint);
            AccountContext ctx = state.snapshot(tx.getAccountId(),
                    lastSeen == null ? null : Instant.ofEpochMilli(lastSeen));
            ScoringResult result = scorer.apply(ctx);
            state.record(tx, result.decision(), maxLookbackMillis);
            fingerprints.asMap().merge(fingerprint, tx.getCreatedAt().toEpochMilli(), Math::max);
            return result;
        }
    }

    private AccountState hydrate(String accountId) {
        AccountState state = new AccountState(historySize);
        AccountHistoryLoader loader = historyLoader.getIfAvailable();
        if (loader == null) {
            return state;
        }
        try {
            List<Transaction> recent = loader.loadRecent(accountId, historySize);
            for (int i = recent.size() - 1; i >= 0; i--) { // oldest first
                Transaction past = recent.get(i);
                state.record(past, past.getDecision(), maxLookbackMillis);
                fingerprints.asMap().merge(fingerprint(past), past.getCreatedAt().toEpochMilli(), Math::max);
            }
        } catch (RuntimeException e) {
            log.warn("Could not hydrate state for account {}; starting cold: {}", accountId, e.getMessage());
        }
        return state;
    }

    static String fingerprint(Transaction tx) {
        return tx.getAccountId() + '|' + tx.getMerchantId() + '|'
                + tx.getAmount().setScale(2, RoundingMode.HALF_UP).toPlainString();
    }

    public long cachedAccounts() {
        return accounts.estimatedSize();
    }

    public long cachedFingerprints() {
        return fingerprints.estimatedSize();
    }

    public double hitRate() {
        return accounts.stats().hitRate();
    }

    public void clear() {
        accounts.invalidateAll();
        fingerprints.invalidateAll();
    }
}

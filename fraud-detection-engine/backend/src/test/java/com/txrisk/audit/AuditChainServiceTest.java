package com.txrisk.audit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.SimpleTransactionStatus;

import com.txrisk.common.HashUtils;
import com.txrisk.common.Tsid;
import com.txrisk.domain.AuditLog;
import com.txrisk.domain.Decision;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class AuditChainServiceTest {

    private static final Instant T0 = Instant.parse("2026-03-10T12:00:00.123Z");

    @Mock
    private JdbcTemplate jdbc;
    @Mock
    private PlatformTransactionManager transactionManager;

    private final AtomicLong ids = new AtomicLong(1);

    private List<AuditLog> buildChain(int length) {
        ChainAppender appender = new ChainAppender(0, HashUtils.GENESIS_HASH, ids::incrementAndGet);
        List<AuditLog> chain = new ArrayList<>();
        for (int i = 0; i < length; i++) {
            Decision decision = i % 7 == 0 ? Decision.BLOCK : i % 3 == 0 ? Decision.REVIEW : Decision.APPROVE;
            chain.add(appender.append(10_000 + i, decision, i % 101, "{\"rules\":[{\"rule\":\"R" + i + "\"}]}",
                    T0.plusMillis(i)));
        }
        return chain;
    }

    private static ChainVerifier runVerifier(List<AuditLog> chain) {
        ChainVerifier verifier = new ChainVerifier();
        for (AuditLog entry : chain) {
            if (!verifier.accept(entry)) {
                break;
            }
        }
        return verifier;
    }

    private static AuditLog copyWith(AuditLog e, Decision decision, int score, String prevHash, String currentHash) {
        return new AuditLog(e.getId(), e.getSequenceNum(), e.getTransactionId(), decision, score,
                e.getRuleBreakdownJson(), prevHash, currentHash, e.getLoggedAt());
    }

    @Test
    @DisplayName("hash = SHA-256(payload + prevHash) with the documented canonical payload")
    void hashFormula() {
        String payload = "1|" + Tsid.encode(42) + "|BLOCK|85|" + T0.toEpochMilli() + "|{}";
        String expected = HashUtils.sha256Hex(payload + HashUtils.GENESIS_HASH);
        assertThat(AuditHasher.hash(1, 42, Decision.BLOCK, 85, T0, "{}", HashUtils.GENESIS_HASH)).isEqualTo(expected);
        assertThat(expected).hasSize(64).matches("[0-9a-f]{64}");
    }

    @Test
    @DisplayName("entries are linked: genesis -> e1 -> e2 ... with gap-free sequence numbers")
    void entriesAreLinked() {
        List<AuditLog> chain = buildChain(5);
        assertThat(chain.get(0).getPrevHash()).isEqualTo(HashUtils.GENESIS_HASH);
        for (int i = 1; i < chain.size(); i++) {
            assertThat(chain.get(i).getPrevHash()).isEqualTo(chain.get(i - 1).getCurrentHash());
            assertThat(chain.get(i).getSequenceNum()).isEqualTo(i + 1);
        }
        chain.forEach(e -> assertThat(AuditHasher.recompute(e)).isEqualTo(e.getCurrentHash()));
    }

    @Test
    @DisplayName("logged_at is truncated to milliseconds so it survives a DATETIME(3) round trip")
    void loggedAtTruncatedToMillis() {
        ChainAppender appender = new ChainAppender(0, HashUtils.GENESIS_HASH, ids::incrementAndGet);
        AuditLog entry = appender.append(1, Decision.APPROVE, 0, "{}", Instant.parse("2026-03-10T12:00:00.123456789Z"));
        assertThat(entry.getLoggedAt()).isEqualTo(Instant.parse("2026-03-10T12:00:00.123Z"));
        assertThat(AuditHasher.recompute(entry)).isEqualTo(entry.getCurrentHash());
    }

    @Test
    @DisplayName("an untouched chain verifies end to end")
    void validChainVerifies() {
        List<AuditLog> chain = buildChain(250);
        ChainVerifier verifier = runVerifier(chain);
        assertThat(verifier.isValid()).isTrue();
        assertThat(verifier.verifiedCount()).isEqualTo(250);
        assertThat(verifier.headHash()).isEqualTo(chain.get(249).getCurrentHash());
    }

    @Test
    @DisplayName("tampering: a rewritten decision is detected at the modified row")
    void detectsModifiedContent() {
        List<AuditLog> chain = buildChain(100);
        AuditLog original = chain.get(41);
        chain.set(41, copyWith(original, Decision.APPROVE, 5, original.getPrevHash(), original.getCurrentHash()));

        ChainVerifier verifier = runVerifier(chain);

        assertThat(verifier.isValid()).isFalse();
        assertThat(verifier.failure().sequenceNum()).isEqualTo(42);
        assertThat(verifier.failure().reason()).startsWith("Tampered content");
        assertThat(verifier.verifiedCount()).isEqualTo(41);
    }

    @Test
    @DisplayName("tampering: re-hashing the modified row breaks the link to the next row")
    void detectsRehashedRow() {
        List<AuditLog> chain = buildChain(100);
        AuditLog original = chain.get(41);
        String forged = AuditHasher.hash(original.getSequenceNum(), original.getTransactionId(), Decision.APPROVE, 5,
                original.getLoggedAt(), original.getRuleBreakdownJson(), original.getPrevHash());
        chain.set(41, copyWith(original, Decision.APPROVE, 5, original.getPrevHash(), forged));

        ChainVerifier verifier = runVerifier(chain);

        assertThat(verifier.failure().sequenceNum()).isEqualTo(43);
        assertThat(verifier.failure().reason()).startsWith("Broken link");
    }

    @Test
    @DisplayName("tampering: a deleted row shows up as a sequence gap")
    void detectsDeletedRow() {
        List<AuditLog> chain = buildChain(50);
        chain.remove(19);

        ChainVerifier verifier = runVerifier(chain);

        assertThat(verifier.isValid()).isFalse();
        assertThat(verifier.failure().reason()).startsWith("Sequence gap");
        assertThat(verifier.failure().sequenceNum()).isEqualTo(21);
    }

    @Test
    @DisplayName("tampering: a forged first entry must still chain from the genesis hash")
    void detectsForgedGenesis() {
        List<AuditLog> chain = buildChain(3);
        AuditLog first = chain.get(0);
        chain.set(0, copyWith(first, first.getDecision(), first.getRiskScore(), "f".repeat(64), first.getCurrentHash()));

        assertThat(runVerifier(chain).failure().reason()).startsWith("Broken link");
    }

    @Nested
    class Service {

        private AuditChainService service;

        @BeforeEach
        @SuppressWarnings("unchecked")
        void setUp() {
            when(jdbc.query(anyString(), any(RowMapper.class))).thenReturn(List.of());
            when(transactionManager.getTransaction(any())).thenReturn(new SimpleTransactionStatus());
            service = new AuditChainService(jdbc, transactionManager, new Tsid(1));
            service.loadHead();
        }

        @Test
        @DisplayName("empty ledger starts at the genesis hash")
        void startsAtGenesis() {
            assertThat(service.headSequence()).isZero();
            assertThat(service.headHash()).isEqualTo(HashUtils.GENESIS_HASH);
        }

        @Test
        @DisplayName("the head advances only after the transaction commits")
        void headAdvancesOnCommit() {
            List<AuditLog> written = service.appendAtomically(appender -> List.of(
                    appender.append(1, Decision.APPROVE, 3, "{}"),
                    appender.append(2, Decision.BLOCK, 90, "{}")));

            assertThat(service.headSequence()).isEqualTo(2);
            assertThat(service.headHash()).isEqualTo(written.get(1).getCurrentHash());
            verify(transactionManager).commit(any());

            AuditLog next = service.appendAtomically(appender -> appender.append(3, Decision.REVIEW, 50, "{}"));
            assertThat(next.getSequenceNum()).isEqualTo(3);
            assertThat(next.getPrevHash()).isEqualTo(written.get(1).getCurrentHash());
        }

        @Test
        @DisplayName("a rolled-back append leaves the head untouched, so the chain has no gap")
        void rollbackKeepsHead() {
            service.appendAtomically(appender -> appender.append(1, Decision.APPROVE, 0, "{}"));
            String headBefore = service.headHash();

            assertThatThrownBy(() -> service.appendAtomically(appender -> {
                appender.append(2, Decision.APPROVE, 0, "{}");
                throw new IllegalStateException("database down");
            })).isInstanceOf(IllegalStateException.class);

            assertThat(service.headSequence()).isEqualTo(1);
            assertThat(service.headHash()).isEqualTo(headBefore);
            verify(transactionManager).rollback(any());

            AuditLog retried = service.appendAtomically(appender -> appender.append(2, Decision.APPROVE, 0, "{}"));
            assertThat(retried.getSequenceNum()).isEqualTo(2);
            assertThat(retried.getPrevHash()).isEqualTo(headBefore);
        }
    }
}

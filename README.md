# Transaction Risk Analyser · Fraud Detection Engine

A real-time fraud scoring engine with a tamper-evident audit ledger and an operations console.

- **Engine**: Java 25, Spring Boot 3.5, Spring Data JPA / Hibernate, MySQL 8, Flyway, Caffeine, Actuator, springdoc-openapi.
- **Console**: React 18, TypeScript, Vite, Tailwind CSS, Framer Motion, Recharts, Lucide.
- **Run it**: `docker compose up --build`. The console is on http://localhost:3000 and Swagger UI on http://localhost:8080/swagger-ui.html.

| Target | Result with `docker compose` on a 4 vCPU machine, first run on an empty database |
|---|---|
| Score and persist 100,000 synthetic transactions in under 40 s | **20.8 s** (4,813 tx/s), including 100,000 hash-chained audit entries; 17.4 s on the second run |
| p95 of indexed flagged-transaction lookups under 80 ms at 100K+ rows | **8.84 ms** over 50 timed queries; 6.5-9.4 ms at 100K, 200K and 300K rows |
| Append-only, tamper-evident audit ledger | `current_hash = SHA-256(payload + prev_hash)`, with no update or delete path in the API and MySQL triggers that reject both |

---

## Contents

1. [Architecture](#architecture)
2. [Running it](#running-it)
3. [The rule engine](#the-rule-engine)
4. [MySQL: batching and indexing](#mysql-batching-and-indexing)
5. [The audit ledger](#the-audit-ledger)
6. [The 100K benchmark](#the-100k-benchmark)
7. [REST API](#rest-api)
8. [The console](#the-console)
9. [Tests](#tests)
10. [Configuration](#configuration)
11. [Project layout](#project-layout)

---

## Architecture

```mermaid
flowchart LR
    subgraph Console["Risk Operations Console · React 18 + Vite, served by nginx"]
        UI["Overview · Flagged Queue · Simulator & 100K test<br/>Rule Studio · Audit Ledger · Inspector drawer"]
    end

    UI -- "/api/v1 (same origin through nginx)" --> API

    subgraph Engine["Fraud engine · Spring Boot 3.5 / Java 25"]
        API["REST controllers"]
        TS["TransactionService"]
        BB["BatchBenchmarkService"]
        GEN["SyntheticTransactionGenerator<br/>2,000 accounts · ~4% injected fraud"]
        SCORE[["scoring thread"]]
        QUEUE[("bounded queue<br/>4 chunks of 2,000")]
        WRITER[["writer thread"]]
        RSE["RiskScoringEngine<br/>Σ weight × severity, clamped 0-100"]
        RULES["FraudRule × 5<br/>Velocity · Amount · Duplicate · Geo · Context"]
        STATE["AccountStateStore<br/>Caffeine event-time sliding windows"]
        RCP["RuleConfigProvider<br/>(rule_configs snapshot)"]
        W["ScoredTransactionWriter<br/>one DB transaction per chunk"]
        AC["AuditChainService<br/>SHA-256 chain · single appender"]
        QR["TransactionQueryRepository<br/>JDBC on covering indexes"]
        AN["AnalyticsService<br/>rollups + 5 s Caffeine cache"]

        API --> TS --> RSE
        API --> BB --> GEN --> SCORE --> QUEUE --> WRITER --> W
        SCORE --> RSE
        RSE --> RULES
        RULES -. thresholds .-> RCP
        RSE <--> STATE
        TS --> W --> AC
        API --> QR
        API --> AN
    end

    subgraph MySQL["MySQL 8"]
        T[("transactions")]
        A[("audit_logs<br/>append-only triggers")]
        R[("rule_configs")]
        S[("stats_hourly<br/>stats_rule_hits")]
        B[("benchmark_runs")]
    end

    W -- "JDBC batches of 1,000<br/>rewriteBatchedStatements" --> T
    AC --> A
    W -- "rollup upserts,<br/>same transaction" --> S
    QR --> T
    AN --> S
    STATE -. "rehydrate evicted accounts<br/>(idx_account_created)" .-> T
    RCP --> R
    BB --> B
```

Scoring a transaction goes through these steps:

1. `RiskScoringEngine` takes the account's lock in `AccountStateStore` and builds an `AccountContext` from that account's sliding windows: recent events, amount history, last trusted location and the last time an identical charge was seen. If Caffeine has evicted the account, the context is reloaded from MySQL first (`idx_account_created`).
2. Each enabled `FraudRule` returns a `RuleResult` with a severity from 0 to 1 and a plain-language explanation. The rule's contribution is `round(weight × severity)`. The contributions are summed and clamped to 0-100, and the total maps to a decision: **0-39 APPROVE, 40-69 REVIEW, 70-100 BLOCK**.
3. The account's windows are updated using event time, not arrival time. A **blocked** transaction still counts toward velocity, but it is not allowed to move the account's trusted amount baseline or location. Otherwise an attacker could teach the engine that their behaviour is normal.
4. One database transaction writes the transaction row, appends the hash-chained audit entry and upserts the analytics rollups.

---

## Running it

### One command (Docker)

```bash
docker compose up --build
```

| Service | URL | Notes |
|---|---|---|
| Console | http://localhost:3000 | nginx serves the built SPA and proxies `/api`, `/actuator` and Swagger to the engine |
| Engine | http://localhost:8080 | Swagger UI at `/swagger-ui.html`, health at `/actuator/health` |
| MySQL 8.0 | localhost:3306 | database `fraud_engine`, user `fraud` / `fraud_pass` |

MySQL starts first. The engine waits for MySQL's health check, and Flyway then creates the schema and triggers. The console waits for the engine's readiness probe. Give Docker about 4 GB of memory: a 1 GB InnoDB buffer pool plus a 1.5 GB JVM heap.

You can override the host ports with `MYSQL_PORT`, `API_PORT` and `CONSOLE_PORT`, for example `MYSQL_PORT=3307 docker compose up --build` when a local MySQL already uses 3306.

To reproduce the headline numbers, open the console, go to **Simulator & 100K Stress Test** and click **Run 100K Synthetic Benchmark**, or call the API:

```bash
curl -X POST "localhost:8080/api/v1/benchmark/run?count=100000"
```

### Local development

Requirements: JDK 25, Maven 3.9+, Node 20+, and a MySQL 8 instance.

```bash
docker compose up -d mysql
```

```bash
cd backend && mvn spring-boot:run
```

```bash
cd frontend && npm install && npm run dev
```

The Vite dev server runs on http://localhost:5173 and proxies `/api` and `/actuator` to `localhost:8080`. Set `VITE_API_TARGET` to point it at another backend.

If you use your own MySQL instead of the compose service, start it with `--skip-log-bin`, or set `log_bin_trust_function_creators=1`, so that the non-root schema owner can create the audit triggers. The `MySQL` section below explains why the binary log is off.

---

## The rule engine

```java
public interface FraudRule {
    String name();
    RuleResult evaluate(Transaction tx, AccountContext ctx, RuleConfig config);
}
```

Rules are stateless Spring beans: the state lives in `AccountContext`, and the thresholds live in `RuleConfig`, which is loaded from the `rule_configs` table. Weights and thresholds are edited at runtime in the Rule Studio, or with `PUT /api/v1/rules/{ruleName}`, and apply to the next transaction scored. A rule that throws is isolated: it is logged, reported as an error result and contributes nothing, so it cannot take the scoring path down.

| Rule | Default weight | Fires when | Severity |
|---|---|---|---|
| `VELOCITY` | 55 | more than `maxTransactions` (5) within `windowSeconds` (60) | 0.75 at the first excess transaction, +0.05 per extra one, capped at 1 |
| `AMOUNT_ANOMALY` | 70 | amount ≥ `multiplier` (5×) the rolling mean, z-score > `zScoreThreshold` (3σ), or amount > `hardLimit` (10,000); needs `minHistory` (5) prior transactions for the relative checks | ratio: 0.6 + 0.05·(ratio − K) · hard limit: 0.85 · both: 1.0 · z-score only: 0.35 (soft) |
| `DUPLICATE` | 45 | same account, merchant and amount within `windowSeconds` (120) | 1.0 |
| `GEO_MISMATCH` | 80 | Haversine distance from the last trusted location implies more than `maxSpeedKmh` (900 km/h) over at least `minDistanceKm` (100 km); a country change within `countryChangeWindowMinutes` (60) is a soft signal | impossible travel 1.0 · country change 0.5 |
| `HIGH_RISK_CONTEXT` | 40 | merchant category in `highRiskCategories` (crypto, wire, gambling) and/or amount > `nightAmountThreshold` (1,000) during local night (`nightStartHour`-`nightEndHour`, local hour estimated as UTC + longitude/15) | category 0.5 · night high-value 0.7 · both 1.0 |

The windows are event-time ring buffers in a Caffeine cache that holds up to 500,000 accounts with a 6 h idle expiry. Duplicate fingerprints (`account|merchant|amount` → last-seen time) are kept in a second, size-bounded cache. Scoring is serialized per account, so two concurrent requests for the same card cannot both read "4 transactions in the window".

---

## MySQL: batching and indexing

### Why the keys are not `IDENTITY`

With `GenerationType.IDENTITY` Hibernate must run each `INSERT` on its own to read the generated key back, which silently turns JDBC batching off. That alone makes 100K inserts take minutes.

The high-volume tables (`transactions`, `audit_logs`) use **application-assigned 64-bit TSIDs** instead: 42 bits of milliseconds since 2024-01-01, a 10-bit node id and a 12-bit per-millisecond counter. The ids are time-ordered, so inserts append to the right edge of the clustered index and avoid random page splits. They are generated without a database round trip. The API sends them as 13-character Crockford Base32 strings, because a 64-bit integer does not fit in a JavaScript number.

The entities implement `Persistable<Long>` with a transient `isNew` flag, so `persist()` never issues a `SELECT` to decide between insert and merge.

### The write path

```yaml
spring.jpa.properties.hibernate:
  jdbc.batch_size: 1000
  order_inserts: true
  order_updates: true
  jdbc.batch_versioned_data: true
```

```
jdbc:mysql://…/fraud_engine?rewriteBatchedStatements=true&cachePrepStmts=true&useServerPrepStmts=true…
```

- Hibernate groups each chunk into `executeBatch()` calls of 1,000 rows, and `rewriteBatchedStatements` makes Connector/J send each batch as one multi-row `INSERT … VALUES (…),(…),…`. Measured with `SHOW GLOBAL STATUS LIKE 'Com_insert'`, 200,000 rows (100K transactions plus 100K audit entries) arrive as **208 INSERT statements**. The integration test checks the same thing with Hibernate statistics.
- The benchmark persists in chunks of 2,000. Each chunk runs `persist` for every row, then `flush()` and `clear()`, all in **one database transaction** together with its audit entries and rollup upserts. The persistence context never grows past one chunk, and each chunk costs one redo-log flush instead of 4,000.
- Scoring and writing overlap. A scoring thread fills a bounded queue (4 chunks) and a writer thread drains it, so the CPU-bound rules run while the previous chunk is in InnoDB.
- Audit payloads are compact: rules that did not trigger are reduced to their score. This cut the average breakdown from about 1.5 KB to about 0.9 KB, and the redo log volume with it.
- After a bulk load the benchmark runs `ANALYZE TABLE`, outside the timed window. InnoDB refreshes its statistics only after about 10% of a table changes. Straight after loading into an empty table the optimizer still believes there are a handful of rows and picks a full scan with a filesort. The Testcontainers test caught this: the p95 was 33 ms before the fix and 8.7 ms after.

**Binary log.** The compose MySQL runs with `--skip-log-bin`. Durability comes from the InnoDB redo log (`innodb_flush_log_at_trx_commit=1`, an fsync on every commit). The binary log is needed only for replication and point-in-time recovery, and on a bulk load it roughly doubles the bytes written. With it off, the non-root schema owner can also create the audit triggers. In production you would keep the binary log on a replica set and size the hardware for it.

### Read path: indexes designed for the queries

```sql
CREATE TABLE transactions (
  id BIGINT PRIMARY KEY,                 -- TSID, time-ordered
  …
  INDEX idx_flagged_created (is_flagged, created_at DESC, triggered_rules),
  INDEX idx_decision_score  (decision, risk_score DESC, created_at DESC),
  INDEX idx_account_created (account_id, created_at DESC)
);
```

| Query (console / API) | Index | Why it is fast |
|---|---|---|
| Flagged queue, newest first | `idx_flagged_created` | equality on `is_flagged`, and the index is already in `created_at DESC` order, so `LIMIT 25` reads 25 entries with no sort |
| Flagged by rule (`rule=GEO_MISMATCH`) | `idx_flagged_created` (covering) | `triggered_rules` is the **trailing column**, so the `LIKE` filter and the `COUNT(*)` for pagination are resolved from the index alone, without a lookup into the clustered index per row. Before this column was added, p95 grew with table size (44 ms at 450K rows). After, it stays at about 9 ms from 100K to 300K rows |
| BLOCK or REVIEW, highest score first | `idx_decision_score` | equality on `decision`, ordered by `risk_score DESC, created_at DESC` |
| Account drill-down | `idx_account_created` | one account's history, newest first; the same index rehydrates evicted accounts |
| Audit ledger page | `idx_audit_seq (sequence_num DESC)` UNIQUE | keyset-ordered page; the unique key also makes a forked chain impossible |

Two smaller fixes found while profiling:

- MySQL 8.0 does not optimize `MAX(col)` over a **descending** index; it scans it. The audit page originally took 60 ms for this reason. Reading the chain head with `ORDER BY sequence_num DESC LIMIT 1` fixed that. Pages are also a range seek, `sequence_num <= head - page × size`, rather than an `OFFSET`, which works because sequence numbers have no gaps. Page 0 and page 7,999 both take 2-4 ms.
- `GET /analytics/summary` originally aggregated `transactions` and took 700 ms at 300K rows. It now reads two rollup tables, `stats_hourly (bucket_start, decision)` and `stats_rule_hits (rule_name, flagged)`. They are maintained with `INSERT … ON DUPLICATE KEY UPDATE x = x + VALUES(x)` in the same transaction as every ingested chunk, and backfilled on startup if empty. The summary now takes 20-40 ms whatever the table size, and a 5-second Caffeine cache absorbs dashboard polling.

Each flagged-queue response includes `queryTimeMs`, measured server-side around the page and count queries. With `explain=true` it also includes the index MySQL actually chose (`EXPLAIN` → `key`). The console shows both next to the results.

---

## The audit ledger

Every scored transaction appends exactly one entry:

```
payload      = sequence_num | transaction_id | decision | risk_score | logged_at_epoch_ms | rule_breakdown_json
current_hash = SHA-256( payload + prev_hash )          -- hex, 64 chars
genesis prev_hash = 64 × "0"
```

- **Single appender.** `AuditChainService` holds a lock across the whole database transaction. The in-memory chain head is published only after the commit succeeds, so a rolled-back chunk cannot leave a gap. The unique index on `sequence_num` is a database-level backstop against forks.
- **Stable bytes.** `rule_breakdown_json` is stored as `TEXT`, not `JSON`. MySQL's `JSON` type normalizes key order and whitespace, so re-reading the value would produce different bytes and every hash would fail verification. `logged_at` is truncated to milliseconds before hashing to match `DATETIME(3)`.
- **Append-only at three layers.**
  1. The API: `AuditController` exposes only `GET /logs` and `GET /verify`; `PUT` and `DELETE` return 405.
  2. The code: `AuditLog` is a Hibernate `@Immutable` entity, and `AuditLogRepository` extends the bare `Repository` interface, so it has no `save`-as-update and no `delete` methods.
  3. The database: `BEFORE UPDATE` and `BEFORE DELETE` triggers `SIGNAL SQLSTATE '45000'`.
- **Verification** (`GET /api/v1/audit/verify`) streams the ledger in 5,000-row keyset pages. For each entry it recomputes the hash and checks the link to the previous entry, and it reports the first broken sequence number with the reason: modified content, a re-hashed row that breaks the next link, a sequence gap from a deleted row, or a forged genesis. Verifying 200K entries takes about 1.8 s, and 300K about 2.7 s. The transaction inspector also re-verifies its own entry on every open.

Tamper demo, which needs root because the app user is blocked by the triggers:

```sql
-- as the app user: rejected by the trigger
UPDATE audit_logs SET risk_score = 0 WHERE sequence_num = 4242;
-- ERROR 1644 (45000): audit_logs is append-only: UPDATE is forbidden

-- as root, simulating an attacker with DBA access
DROP TRIGGER trg_audit_logs_no_update;
UPDATE audit_logs SET risk_score = 0 WHERE sequence_num = 4242;
```

After this, **Verify Ledger Integrity** in the console turns red: `Tampering detected at sequence #4,242 — Tampered content: recomputed SHA-256 does not match the stored current_hash`. It shows the expected and stored hashes and links to the affected transaction.

---

## The 100K benchmark

`POST /api/v1/benchmark/run?count=100000` starts an asynchronous job. Poll `GET /api/v1/benchmark/status/{jobId}`; the console does this every 400 ms to drive its progress bar.

1. **Generate** 100,000 transactions for 2,000 accounts over 7 days. Each account gets a home city, a log-normal spending baseline and a day/night activity pattern. About 4% fraud is injected and labelled: velocity bursts (40% of the fraud budget), impossible-travel pairs (20%), duplicate swipes (20%) and amount spikes (20%, half of them above $10K and half at local night). Every run uses a fresh cohort of account ids, so runs never contaminate each other's sliding windows.
2. **Score and persist** through the two-stage pipeline described above. **The timed window covers this stage only**: generation time is reported separately.
3. **Measure** 5 warm-up queries (excluded), then **50 timed indexed lookups** that rotate through the flagged queue, BLOCK by score, REVIEW by score, account drill-down and flagged-by-rule. Report p50/p95/p99/max and the access path of each probe.
4. **Report** throughput, decision counts, rule hits, detection quality against the injected labels (recall, precision and per-scenario detection rate), the audit chain head, and pass or fail for both SLAs. The run is saved to `benchmark_runs`.

### Sample output

The following was captured from the `docker compose` stack on the reference machine (4 vCPU, 15 GB RAM; MySQL, engine and console in containers on the same host). It is the first run on an empty database: one audit entry already existed from a smoke-test transaction, so `auditHeadSequence` is 100,001. The report is abridged: `latency.probes` keeps one of each of the five query shapes out of the 50 timed lookups.

```bash
curl -s -X POST "localhost:8080/api/v1/benchmark/run?count=100000"
# … poll /api/v1/benchmark/status/{jobId} until COMPLETED, then read .report
```

```json
{
  "totalTransactions": 100000,
  "accountCount": 2000,
  "chunkSize": 2000,
  "jdbcBatchSize": 1000,
  "generationMs": 438,
  "scoringMs": 4827,
  "persistenceMs": 19988,
  "elapsedMs": 20777,
  "throughputTxPerSec": 4813.0,
  "flaggedCount": 2847,
  "blockedCount": 1207,
  "reviewCount": 1640,
  "approvedCount": 97153,
  "flaggedRatePct": 2.85,
  "ruleHitCounts": {
    "VELOCITY": 796,
    "AMOUNT_ANOMALY": 3920,
    "DUPLICATE": 479,
    "GEO_MISMATCH": 400,
    "HIGH_RISK_CONTEXT": 3185
  },
  "detection": {
    "injectedScenarioTransactions": {
      "VELOCITY_BURST": 1600,
      "IMPOSSIBLE_TRAVEL": 800,
      "DUPLICATE": 800,
      "AMOUNT_SPIKE": 800
    },
    "expectedFraud": 2474,
    "truePositives": 2474,
    "falsePositives": 373,
    "falseNegatives": 0,
    "recallPct": 100.0,
    "precisionPct": 86.9,
    "perScenario": {
      "VELOCITY_BURST": {
        "attackTransactions": 795,
        "detected": 795,
        "detectionRatePct": 100.0
      },
      "IMPOSSIBLE_TRAVEL": {
        "attackTransactions": 400,
        "detected": 400,
        "detectionRatePct": 100.0
      },
      "DUPLICATE": {
        "attackTransactions": 479,
        "detected": 479,
        "detectionRatePct": 100.0
      },
      "AMOUNT_SPIKE": {
        "attackTransactions": 800,
        "detected": 800,
        "detectionRatePct": 100.0
      }
    }
  },
  "latency": {
    "samples": 50,
    "warmupQueries": 5,
    "p50Ms": 4.75,
    "p95Ms": 8.84,
    "p99Ms": 13.78,
    "maxMs": 13.78,
    "meanMs": 5.22,
    "probes": [
      {
        "query": "flagged queue, newest first",
        "accessPath": "idx_flagged_created",
        "ms": 5.23,
        "rows": 2847
      },
      {
        "query": "BLOCK tier by score",
        "accessPath": "idx_decision_score",
        "ms": 8.24,
        "rows": 1207
      },
      {
        "query": "REVIEW tier by score",
        "accessPath": "idx_decision_score",
        "ms": 5.7,
        "rows": 1408
      },
      {
        "query": "account drill-down",
        "accessPath": "idx_account_created",
        "ms": 4.78,
        "rows": 4
      },
      {
        "query": "flagged by rule DUPLICATE",
        "accessPath": "idx_flagged_created",
        "ms": 6.92,
        "rows": 479
      }
    ]
  },
  "p95QueryLatencyMs": 8.84,
  "auditEntriesWritten": 100000,
  "auditHeadSequence": 100001,
  "totalRowsInTable": 100001,
  "sla": {
    "elapsedTargetMs": 40000,
    "elapsedPassed": true,
    "p95TargetMs": 80.0,
    "p95Passed": true
  }
}
```

| Run on the same stack | Rows in `transactions` | Ingest (score + persist) | Throughput | p95 lookup | Recall / precision |
|---|---|---|---|---|---|
| 1st 100K (fresh database) | 100,001 | **20.8 s** | 4,813 tx/s | **8.84 ms** | 100% / 86.9% |
| 2nd 100K | 200,001 | **17.4 s** | 5,746 tx/s | **6.53 ms** | 100% / 87.6% |

On the same stack after the second run, `GET /audit/verify` re-hashed all 200,001 entries in 1.8 s, an audit-ledger page took 3.4 ms (page 0) and 1.9 ms (page 7,999), and the analytics summary took 35 ms.

In `injectedScenarioTransactions`, a velocity burst counts all of its 8-12 transactions, but only the ones past the velocity limit (the 6th onward) are fraud by definition. This is why `perScenario.VELOCITY_BURST.attackTransactions` is about half of the injected count. Precision counts every flagged transaction that was not injected fraud as a false positive. On this data almost all of them are REVIEW decisions (not BLOCK) for genuine purchases at five or more times the account's rolling mean, about half of them at a high-risk merchant category. That is the step-up/review band doing its job.

Your numbers depend mostly on disk fsync latency and on how many cores MySQL and the engine share. On the same host without Docker, runs took 17-20 s with p95 of 8.7-9.4 ms at 100K, 200K and 300K rows.

---

## REST API

Base path: `/api/v1`. All endpoints are documented in Swagger UI at `/swagger-ui.html`.

| Method | Path | Purpose |
|---|---|---|
| `POST` | `/transactions/score` | Score one transaction and persist it with its audit entry. Returns the decision, score, per-rule breakdown, audit hashes and `processingTimeMs`. `createdAt` is optional and lets you replay historical streams |
| `GET` | `/transactions/flagged` | Flagged queue. Filters: `decision` (REVIEW, BLOCK), `minScore`, `rule`, `accountId`, `search` (id, account or merchant prefix); `sort` (RECENT, SCORE), `page`, `size` (max 200), `explain`. Returns `queryTimeMs`, `accessPath` and `explainedKey` |
| `GET` | `/transactions/{id}` | Full detail: rule breakdown, geo, device, audit entry and server-side `auditVerified` |
| `POST` | `/benchmark/run?count=100000` | Start a benchmark (202 Accepted; 409 if one is already running) |
| `GET` | `/benchmark/status/{jobId}` | Phase, progress, live throughput, and the final report when done |
| `GET` | `/benchmark/active` · `/latest` · `/history` | The running job (204 when idle), the last report, the last 20 runs |
| `GET` | `/analytics/summary` | KPIs, risk tiers, rule hits, hourly volume over 7 days, recent alerts, performance and engine state |
| `GET` | `/rules` | Rule configs with their defaults |
| `PUT` | `/rules/{ruleName}` | Partial update of `enabled`, `weight` (0-100) and `thresholds`. Values are validated per key; unknown keys return 400; a concurrent edit returns 409 (optimistic lock) |
| `GET` | `/audit/logs?page&size` | Ledger page, newest first, with `queryTimeMs` |
| `GET` | `/audit/verify` | Full chain verification |

Example:

```bash
curl -s -X POST localhost:8080/api/v1/transactions/score -H 'Content-Type: application/json' -d '{
  "accountId": "ACC-DEMO-0001", "merchantId": "M-00042", "merchantCategory": "GROCERY",
  "amount": 84.20, "currency": "USD", "latitude": 40.7128, "longitude": -74.0060,
  "countryCode": "US", "ipAddress": "203.0.113.10", "deviceId": "dev-7f3a"
}'
```

---

## The console

A dark Fintech Risk Operations Console: an obsidian `#090D16` canvas, glass surfaces in `#111827` with 1px `rgba(255,255,255,0.08)` borders, and Inter with JetBrains Mono.

| Tab | What it does |
|---|---|
| **Command Overview** | Four KPI tiles that count up when values change (Total Scored, Flagged Rate, Peak Throughput, p95 Query Latency). Risk-tier donut, fraud hits by rule (hits on flagged transactions vs soft signals on approved ones), hourly scoring volume, a recent high-risk alert feed and an engine-state strip. Every chart has a table view |
| **Flagged Queue** | Search, decision, rule, account, min-score and sort filters over the indexed queue, with the live `queryTimeMs` badge and the index MySQL chose |
| **Simulator & 100K Stress Test** | Five attack presets (Normal Purchase, Velocity Attack, Impossible Travel, Amount Spike, Duplicate Swipe). Each replays backdated account history for a fresh account, then scores the final transaction and shows the animated gauge and per-rule contributions. Next to it is the benchmark launcher: progress for scored vs persisted rows, an elapsed timer, live throughput, and pass/fail badges for < 40 s and p95 < 80 ms |
| **Rule Engine Studio** | One card per rule with an enable toggle (saved immediately), a weight slider and threshold inputs. Edits are saved to `rule_configs` and can be reset to defaults |
| **Immutable Audit Ledger** | A monospace ledger showing seq #, tx_id, decision and `prev_hash → current_hash`, with copy-to-clipboard tooltips. **Verify Ledger Integrity** shows an animated pass state, or the tampered sequence with the expected and stored hashes |

Clicking any transaction opens the **Inspector** drawer. It shows a radial 0-100 gauge with the decision bands, contribution bars and explanations for every rule, the coordinates and impossible-travel route with distance and implied speed, and the audit entry's prev → current hash with a verified shield.

Motion: cards lift on hover (`y: -4`, spring stiffness 300 and damping 24) with a radial glow that follows the pointer in the card's accent color. Sections enter in a stagger, the engine-health dot pulses, and the latency badge animates on every new measurement. `prefers-reduced-motion` is respected.

Chart colors are validated: categorical series use a CVD-checked palette tested against the `#111827` surface. APPROVE, REVIEW and BLOCK use a reserved status palette, and decisions are always shown with an icon and a label, never by color alone.

---

## Tests

```bash
cd backend && mvn test
```

**91 tests**:

| Suite | Covers |
|---|---|
| `VelocityRuleTest`, `AmountAnomalyRuleTest`, `DuplicateTransactionRuleTest`, `GeoMismatchRuleTest`, `HighRiskContextRuleTest` | Normal, boundary (exactly at the threshold or window edge) and fraud cases for every rule, plus config overrides and explanation text |
| `RiskScoringEngineTest` | Weighted aggregation, clamping at 100, the 39/40 and 69/70 decision thresholds, disabled rules, missing config, a throwing rule, zero weight. With the real rules and state: velocity bursts, duplicates, blocked transactions not poisoning the baseline, account isolation |
| `AuditChainServiceTest` | The exact hash formula, linkage, millisecond truncation, and detection of modified content, a re-hashed row, a deleted row and a forged genesis. Through the service: genesis, head advancing only on commit, rollback keeping the head |
| `BatchPersistenceIntegrationTest` (H2, MySQL mode) | A 6,000-transaction run: JDBC batching actually happens (Hibernate statistics: prepared statements < inserts / 100), detection quality, rollups equal to full-scan aggregates, every flagged-queue filter returning correct rows, the account loader, and the chain verifying |
| `ApiIntegrationTest` (MockMvc) | Scoring and inspecting, duplicates, validation errors, the rules API, the audit API (PUT and DELETE rejected), the async benchmark API, analytics |
| `MySqlContainerIntegrationTest` (Testcontainers, `mysql:8.0`) | A 20K run on real MySQL: SLA, recall, `EXPLAIN` uses `idx_flagged_created` and `idx_decision_score`, and the triggers reject `UPDATE` and `DELETE`. Skipped automatically when Docker is unavailable |

The console type-checks and builds with `cd frontend && npm run build`.

---

## Configuration

`backend/src/main/resources/application.yml`. All of these settings can be overridden with environment variables.

| Setting | Default | |
|---|---|---|
| `DB_HOST` / `DB_PORT` / `DB_NAME` / `DB_USER` / `DB_PASSWORD` | `localhost` / `3306` / `fraud_engine` / `fraud` / `fraud_pass` | |
| `CORS_ALLOWED_ORIGINS` | `http://localhost:[*],http://127.0.0.1:[*],http://localhost` | origin patterns; set your real console origin in production |
| `fraud-engine.benchmark.*` | count 100,000 (max 1,000,000), chunk 2,000, 2,000 accounts, fraud ratio 0.04, 50 probes, SLA 40,000 ms / 80 ms | |
| `fraud-engine.state.*` | 500,000 accounts, 6 h idle expiry, 2M duplicate fingerprints, 50-event history, 30 min look-back | |
| `spring.datasource.hikari.maximum-pool-size` | 12 | |

---

## Project layout

```
backend/
  src/main/java/com/txrisk/
    engine/            FraudRule, RiskScoringEngine, AccountStateStore (Caffeine windows), rules/
    audit/             AuditChainService, AuditHasher, ChainAppender, ChainVerifier
    benchmark/         SyntheticTransactionGenerator, BatchBenchmarkService, BenchmarkReport
    query/             TransactionQueryRepository (indexed JDBC reads), StatsRollupRepository
    service/           TransactionService, ScoredTransactionWriter, RuleConfigService, AnalyticsService
    web/               REST controllers, DTOs, GlobalExceptionHandler
    domain/ repository/ config/ common/
  src/main/resources/db/migration/{mysql,h2}/   Flyway: schema, audit triggers, rollups
  src/test/java/...    unit, integration and Testcontainers tests
  Dockerfile
frontend/
  src/views/           Overview, FlaggedQueue, ScoringSimulator + BenchmarkPanel, RuleStudio, AuditLedger
  src/components/      GlassCard, KpiCard, RiskGauge, RuleBreakdown, InspectorDrawer, GeoTrace, HashText, …
  src/api/             typed client + wire types
  nginx/default.conf.template, Dockerfile
docker-compose.yml
```

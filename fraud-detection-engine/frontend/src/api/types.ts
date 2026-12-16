// Wire types mirroring the Spring Boot DTOs (com.txrisk.*). Ids are 13-char Crockford Base32 TSIDs:
// 64-bit keys do not fit in a JS number, so the API never sends them as numbers.

export type Decision = 'APPROVE' | 'REVIEW' | 'BLOCK';

export type RuleName = 'VELOCITY' | 'AMOUNT_ANOMALY' | 'DUPLICATE' | 'GEO_MISMATCH' | 'HIGH_RISK_CONTEXT';

export interface RuleResult {
  rule: RuleName | string;
  enabled: boolean;
  triggered: boolean;
  severity: number;
  score: number;
  explanation: string;
  details?: Record<string, unknown>;
}

export interface AuditEntry {
  id: string;
  sequenceNum: number;
  transactionId: string;
  decision: Decision;
  riskScore: number;
  prevHash: string;
  currentHash: string;
  loggedAt: string;
}

export interface ScoreRequest {
  accountId: string;
  merchantId: string;
  merchantCategory: string;
  amount: number;
  currency: string;
  latitude: number;
  longitude: number;
  countryCode: string;
  ipAddress?: string;
  deviceId?: string;
  createdAt?: string;
}

export interface ScoreResponse {
  transactionId: string;
  accountId: string;
  merchantId: string;
  merchantCategory: string;
  amount: number;
  currency: string;
  countryCode: string;
  latitude: number;
  longitude: number;
  createdAt: string;
  riskScore: number;
  decision: Decision;
  flagged: boolean;
  triggeredRules: string[];
  rules: RuleResult[];
  audit: AuditEntry;
  processingTimeMs: number;
}

export interface TransactionDetail {
  id: string;
  accountId: string;
  merchantId: string;
  merchantCategory: string;
  amount: number;
  currency: string;
  latitude: number;
  longitude: number;
  countryCode: string;
  ipAddress: string | null;
  deviceId: string | null;
  createdAt: string;
  riskScore: number;
  decision: Decision;
  flagged: boolean;
  triggeredRules: string[];
  rules: RuleResult[];
  audit: AuditEntry | null;
  auditVerified: boolean;
  queryTimeMs: number;
}

export interface TransactionSummary {
  id: string;
  accountId: string;
  merchantId: string;
  merchantCategory: string;
  amount: number;
  currency: string;
  countryCode: string;
  createdAt: string;
  riskScore: number;
  decision: Decision;
  triggeredRules: string[];
}

export interface FlaggedPage {
  content: TransactionSummary[];
  page: number;
  size: number;
  totalElements: number;
  totalPages: number;
  queryTimeMs: number;
  accessPath: string;
  explainedKey: string | null;
}

export type FlaggedSort = 'RECENT' | 'SCORE';

export interface FlaggedQuery {
  decision?: Exclude<Decision, 'APPROVE'>;
  minScore?: number;
  rule?: string;
  accountId?: string;
  search?: string;
  sort?: FlaggedSort;
  page?: number;
  size?: number;
  explain?: boolean;
}

export interface TierCount {
  decision: Decision;
  count: number;
  pct: number;
}

export interface RuleHit {
  rule: string;
  displayName: string;
  hits: number;
  flaggedHits: number;
}

export interface TimeBucket {
  bucket: string;
  total: number;
  flagged: number;
  blocked: number;
}

export interface Performance {
  peakThroughputTxPerSec: number;
  lastBenchmarkElapsedMs: number | null;
  lastBenchmarkP95Ms: number | null;
  lastBenchmarkThroughput: number | null;
  lastBenchmarkTransactions: number | null;
  lastBenchmarkSlaPassed: boolean | null;
  lastBenchmarkAt: string | null;
  liveQueryP95Ms: number;
  liveQuerySamples: number;
}

export interface EngineState {
  cachedAccounts: number;
  cachedFingerprints: number;
  auditChainLength: number;
  auditHeadHash: string;
  rulesEnabled: number;
  rulesTotal: number;
}

export interface AnalyticsSummary {
  generatedAt: string;
  totalTransactions: number;
  flaggedCount: number;
  blockedCount: number;
  reviewCount: number;
  approvedCount: number;
  flaggedRatePct: number;
  avgRiskScore: number;
  riskTiers: TierCount[];
  ruleHits: RuleHit[];
  timeSeries: TimeBucket[];
  recentAlerts: TransactionSummary[];
  performance: Performance;
  engine: EngineState;
  queryTimeMs: number;
}

export type ThresholdValue = number | string | boolean;

export interface RuleView {
  ruleName: RuleName | string;
  displayName: string;
  description: string;
  enabled: boolean;
  weight: number;
  thresholds: Record<string, ThresholdValue>;
  defaultWeight: number;
  defaultThresholds: Record<string, ThresholdValue>;
  updatedAt: string;
  version: number;
}

export interface RuleUpdateRequest {
  enabled?: boolean;
  weight?: number;
  thresholds?: Record<string, ThresholdValue>;
}

export interface AuditPage {
  content: AuditEntry[];
  page: number;
  size: number;
  totalElements: number;
  totalPages: number;
  headHash: string;
  queryTimeMs: number;
}

export interface AuditVerification {
  valid: boolean;
  entriesVerified: number;
  chainLength: number;
  headHash: string;
  brokenAtSequence: number | null;
  brokenTransactionId: string | null;
  reason: string | null;
  expectedHash: string | null;
  actualHash: string | null;
  elapsedMs: number;
  verifiedAt: string;
}

export type BenchmarkState = 'QUEUED' | 'GENERATING' | 'SCORING' | 'MEASURING' | 'COMPLETED' | 'FAILED';

export interface ScenarioDetection {
  attackTransactions: number;
  detected: number;
  detectionRatePct: number;
}

export interface ProbeSample {
  query: string;
  accessPath: string;
  ms: number;
  rows: number;
}

export interface BenchmarkReport {
  jobId: string;
  runTag: string;
  totalTransactions: number;
  accountCount: number;
  chunkSize: number;
  jdbcBatchSize: number;
  generationMs: number;
  scoringMs: number;
  persistenceMs: number;
  elapsedMs: number;
  throughputTxPerSec: number;
  flaggedCount: number;
  blockedCount: number;
  reviewCount: number;
  approvedCount: number;
  flaggedRatePct: number;
  ruleHitCounts: Record<string, number>;
  detection: {
    injectedScenarioTransactions: Record<string, number>;
    expectedFraud: number;
    truePositives: number;
    falsePositives: number;
    falseNegatives: number;
    recallPct: number;
    precisionPct: number;
    perScenario: Record<string, ScenarioDetection>;
  };
  latency: {
    samples: number;
    warmupQueries: number;
    p50Ms: number;
    p95Ms: number;
    p99Ms: number;
    maxMs: number;
    meanMs: number;
    probes: ProbeSample[];
  };
  p95QueryLatencyMs: number;
  auditEntriesWritten: number;
  auditHeadSequence: number;
  auditHeadHash: string;
  totalRowsInTable: number;
  sla: {
    elapsedTargetMs: number;
    elapsedPassed: boolean;
    p95TargetMs: number;
    p95Passed: boolean;
  };
  startedAt: string;
  completedAt: string;
}

export interface BenchmarkStatus {
  jobId: string;
  status: BenchmarkState;
  phase: string;
  totalTransactions: number;
  scored: number;
  persisted: number;
  progressPct: number;
  elapsedMs: number;
  throughputTxPerSec: number;
  createdAt: string;
  startedAt: string | null;
  report: BenchmarkReport | null;
  error: string | null;
}

export interface BenchmarkRunSummary {
  jobId: string;
  completedAt: string;
  totalTransactions: number;
  elapsedMs: number;
  throughputTxPerSec: number;
  flaggedCount: number;
  p95QueryLatencyMs: number;
  slaPassed: boolean;
}

export interface HealthStatus {
  status: 'UP' | 'DOWN' | 'OUT_OF_SERVICE' | 'UNKNOWN' | string;
  components?: Record<string, { status: string; details?: Record<string, unknown> }>;
}

export interface ApiErrorBody {
  status?: number;
  error?: string;
  message?: string;
  fieldErrors?: Record<string, string>;
}

import type {
  AnalyticsSummary,
  ApiErrorBody,
  AuditPage,
  AuditVerification,
  BenchmarkRunSummary,
  BenchmarkStatus,
  FlaggedPage,
  FlaggedQuery,
  HealthStatus,
  RuleUpdateRequest,
  RuleView,
  ScoreRequest,
  ScoreResponse,
  TransactionDetail,
} from './types';

/** API base. Empty means same-origin: Vite's dev proxy or nginx in Docker forwards /api to the engine. */
const BASE = (import.meta.env.VITE_API_BASE as string | undefined)?.replace(/\/$/, '') ?? '';

export class ApiError extends Error {
  readonly status: number;
  readonly body: ApiErrorBody | null;

  constructor(status: number, message: string, body: ApiErrorBody | null) {
    super(message);
    this.name = 'ApiError';
    this.status = status;
    this.body = body;
  }
}

type Query = Record<string, string | number | boolean | undefined | null>;

function buildUrl(path: string, query?: Query): string {
  const params = new URLSearchParams();
  if (query) {
    for (const [key, value] of Object.entries(query)) {
      if (value === undefined || value === null || value === '') continue;
      params.set(key, String(value));
    }
  }
  const qs = params.toString();
  return `${BASE}${path}${qs ? `?${qs}` : ''}`;
}

async function request<T>(method: string, path: string, options: { query?: Query; body?: unknown; signal?: AbortSignal } = {}): Promise<T> {
  let response: Response;
  try {
    response = await fetch(buildUrl(path, options.query), {
      method,
      headers: options.body !== undefined ? { 'Content-Type': 'application/json', Accept: 'application/json' } : { Accept: 'application/json' },
      body: options.body !== undefined ? JSON.stringify(options.body) : undefined,
      signal: options.signal,
    });
  } catch (cause) {
    if (cause instanceof DOMException && cause.name === 'AbortError') throw cause;
    throw new ApiError(0, 'Fraud engine unreachable - is the backend running on :8080?', null);
  }

  if (response.status === 204) return undefined as T;

  const text = await response.text();
  let payload: unknown = null;
  if (text) {
    try {
      payload = JSON.parse(text);
    } catch {
      payload = null;
    }
  }

  if (!response.ok) {
    const body = (payload ?? null) as ApiErrorBody | null;
    const fieldErrors = body?.fieldErrors ? Object.entries(body.fieldErrors).map(([f, m]) => `${f}: ${m}`).join('; ') : '';
    const message = fieldErrors || body?.message || body?.error || `${response.status} ${response.statusText}`;
    throw new ApiError(response.status, message, body);
  }
  return payload as T;
}

export const api = {
  health: (signal?: AbortSignal) => request<HealthStatus>('GET', '/actuator/health', { signal }),

  summary: (signal?: AbortSignal) => request<AnalyticsSummary>('GET', '/api/v1/analytics/summary', { signal }),

  score: (body: ScoreRequest) => request<ScoreResponse>('POST', '/api/v1/transactions/score', { body }),

  flagged: (query: FlaggedQuery, signal?: AbortSignal) =>
    request<FlaggedPage>('GET', '/api/v1/transactions/flagged', { query: { ...query }, signal }),

  transaction: (id: string, signal?: AbortSignal) =>
    request<TransactionDetail>('GET', `/api/v1/transactions/${encodeURIComponent(id)}`, { signal }),

  rules: (signal?: AbortSignal) => request<RuleView[]>('GET', '/api/v1/rules', { signal }),

  updateRule: (ruleName: string, body: RuleUpdateRequest) =>
    request<RuleView>('PUT', `/api/v1/rules/${encodeURIComponent(ruleName)}`, { body }),

  auditLogs: (page: number, size: number, signal?: AbortSignal) =>
    request<AuditPage>('GET', '/api/v1/audit/logs', { query: { page, size }, signal }),

  verifyAudit: () => request<AuditVerification>('GET', '/api/v1/audit/verify'),

  startBenchmark: (count: number) => request<BenchmarkStatus>('POST', '/api/v1/benchmark/run', { query: { count } }),

  benchmarkStatus: (jobId: string, signal?: AbortSignal) =>
    request<BenchmarkStatus>('GET', `/api/v1/benchmark/status/${encodeURIComponent(jobId)}`, { signal }),

  /** Resolves to undefined (HTTP 204) when no benchmark is running. */
  activeBenchmark: (signal?: AbortSignal) => request<BenchmarkStatus | undefined>('GET', '/api/v1/benchmark/active', { signal }),

  benchmarkHistory: (signal?: AbortSignal) => request<BenchmarkRunSummary[]>('GET', '/api/v1/benchmark/history', { signal }),
};

export function errorMessage(error: unknown): string {
  if (error instanceof ApiError) return error.message;
  if (error instanceof Error) return error.message;
  return String(error);
}

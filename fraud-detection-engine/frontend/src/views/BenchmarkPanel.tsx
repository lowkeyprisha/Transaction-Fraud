import { AnimatePresence, motion } from 'framer-motion';
import { CheckCircle2, CircleDashed, Cpu, Database, History, Rocket, Target, Timer, XCircle, Zap } from 'lucide-react';
import { useCallback, useEffect, useRef, useState, type ReactNode } from 'react';
import { api } from '../api/client';
import type { BenchmarkReport, BenchmarkRunSummary, BenchmarkStatus } from '../api/types';
import { Button, Segmented } from '../components/controls';
import { ErrorBanner } from '../components/Feedback';
import { CardHeader, GlassCard } from '../components/GlassCard';
import { HashText } from '../components/HashText';
import { useInspector } from '../components/inspector';
import { useNow } from '../hooks/useNow';
import { RULE_ORDER, SLA, ruleLabel } from '../lib/domain';
import { formatCompact, formatDateTime, formatDecimal, formatInt, formatMs } from '../lib/format';
import { cn } from '../lib/cn';

const COUNTS = ['10000', '50000', '100000', '250000'] as const;
type CountOption = (typeof COUNTS)[number];

const TERMINAL = new Set(['COMPLETED', 'FAILED']);

const SCENARIO_LABELS: Record<string, string> = {
  VELOCITY_BURST: 'Velocity bursts',
  IMPOSSIBLE_TRAVEL: 'Impossible travel',
  DUPLICATE: 'Duplicate swipes',
  AMOUNT_SPIKE: 'Amount spikes',
};

type BadgeState = 'pending' | 'pass' | 'fail';

function SlaBadge({ state, label, value }: { state: BadgeState; label: string; value: ReactNode }) {
  const styles: Record<BadgeState, string> = {
    pending: 'border-white/[0.08] bg-white/[0.03]',
    pass: 'border-emerald-500/40 bg-emerald-500/[0.08]',
    fail: 'border-rose-500/40 bg-rose-500/[0.08]',
  };
  return (
    <motion.div layout className={cn('flex items-center gap-3 rounded-xl border px-3.5 py-3', styles[state])}>
      <AnimatePresence mode="wait" initial={false}>
        <motion.span key={state} initial={{ scale: 0.5, opacity: 0 }} animate={{ scale: 1, opacity: 1 }} exit={{ scale: 0.5, opacity: 0 }} transition={{ type: 'spring', stiffness: 400, damping: 20 }}>
          {state === 'pass' ? (
            <CheckCircle2 size={20} className="text-emerald-400" aria-hidden />
          ) : state === 'fail' ? (
            <XCircle size={20} className="text-rose-400" aria-hidden />
          ) : (
            <CircleDashed size={20} className="text-ink-muted" aria-hidden />
          )}
        </motion.span>
      </AnimatePresence>
      <div className="min-w-0">
        <p className="text-[11px] uppercase tracking-[0.08em] text-ink-secondary">{label}</p>
        <p className="text-sm font-semibold text-ink">
          {value}
          <span className="ml-2 text-[11px] font-medium uppercase tracking-wider text-ink-muted">{state === 'pending' ? 'pending' : state === 'pass' ? 'pass' : 'fail'}</span>
        </p>
      </div>
    </motion.div>
  );
}

function Metric({ icon, label, value, sub }: { icon: ReactNode; label: string; value: ReactNode; sub?: ReactNode }) {
  return (
    <div className="rounded-xl border border-white/[0.06] bg-white/[0.02] p-3">
      <p className="flex items-center gap-1.5 text-[11px] uppercase tracking-[0.08em] text-ink-secondary">
        {icon}
        {label}
      </p>
      <p className="mt-1 text-lg font-semibold tracking-tight text-ink">{value}</p>
      {sub && <p className="text-[11px] text-ink-muted">{sub}</p>}
    </div>
  );
}

function ReportView({ report }: { report: BenchmarkReport }) {
  const d = report.detection;
  const probes = [...report.latency.probes].sort((a, b) => b.ms - a.ms).slice(0, 5);
  const maxHits = Math.max(1, ...Object.values(report.ruleHitCounts));
  return (
    <motion.div initial={{ opacity: 0, y: 10 }} animate={{ opacity: 1, y: 0 }} className="space-y-4">
      <div className="grid grid-cols-2 gap-3 lg:grid-cols-4">
        <Metric icon={<Timer size={12} aria-hidden />} label="Ingest" value={formatMs(report.elapsedMs)} sub={`scoring ${formatMs(report.scoringMs)} · gen ${formatMs(report.generationMs)}`} />
        <Metric icon={<Zap size={12} aria-hidden />} label="Throughput" value={`${formatInt(report.throughputTxPerSec)} tx/s`} sub={`JDBC batch ${report.jdbcBatchSize} · chunk ${formatInt(report.chunkSize)}`} />
        <Metric icon={<Target size={12} aria-hidden />} label="Recall" value={`${formatDecimal(d.recallPct, 1)}%`} sub={`precision ${formatDecimal(d.precisionPct, 1)}% · ${formatInt(d.expectedFraud)} injected`} />
        <Metric icon={<Database size={12} aria-hidden />} label="p95 lookup" value={formatMs(report.latency.p95Ms)} sub={`p50 ${formatMs(report.latency.p50Ms)} · p99 ${formatMs(report.latency.p99Ms)}`} />
      </div>

      <div className="grid grid-cols-1 gap-4 lg:grid-cols-2">
        <div className="rounded-xl border border-white/[0.06] bg-white/[0.02] p-3.5">
          <p className="mb-2.5 text-[11px] uppercase tracking-[0.08em] text-ink-secondary">Rule hits in this run</p>
          <div className="space-y-2">
            {RULE_ORDER.map((rule) => {
              const hits = report.ruleHitCounts[rule] ?? 0;
              return (
                <div key={rule} className="grid grid-cols-[110px,1fr,56px] items-center gap-2 text-xs">
                  <span className="truncate text-ink">{ruleLabel(rule)}</span>
                  <span className="h-1.5 overflow-hidden rounded-full bg-white/[0.05]">
                    <motion.span className="block h-full rounded-r-[3px] bg-[#338CED]" initial={{ width: 0 }} animate={{ width: `${(hits / maxHits) * 100}%` }} transition={{ duration: 0.8 }} />
                  </span>
                  <span className="text-right font-mono tabular-nums text-ink">{formatInt(hits)}</span>
                </div>
              );
            })}
          </div>
          <p className="mt-3 text-[11px] text-ink-muted">
            {formatInt(report.flaggedCount)} flagged ({formatDecimal(report.flaggedRatePct, 2)}%) · {formatInt(report.reviewCount)} review · {formatInt(report.blockedCount)} block
          </p>
        </div>
        <div className="rounded-xl border border-white/[0.06] bg-white/[0.02] p-3.5">
          <p className="mb-2.5 text-[11px] uppercase tracking-[0.08em] text-ink-secondary">Detection by injected scenario</p>
          <table className="w-full text-xs">
            <tbody>
              {Object.entries(d.perScenario).map(([name, s]) => (
                <tr key={name} className="border-b border-white/[0.04] last:border-0">
                  <td className="py-1.5 text-ink">{SCENARIO_LABELS[name] ?? name}</td>
                  <td className="py-1.5 text-right font-mono tabular-nums text-ink-secondary">
                    {formatInt(s.detected)}/{formatInt(s.attackTransactions)}
                  </td>
                  <td className="py-1.5 pl-3 text-right font-mono tabular-nums text-ink">{formatDecimal(s.detectionRatePct, 1)}%</td>
                </tr>
              ))}
            </tbody>
          </table>
          <p className="mt-3 text-[11px] text-ink-muted">
            TP {formatInt(d.truePositives)} · FP {formatInt(d.falsePositives)} · FN {formatInt(d.falseNegatives)}
          </p>
        </div>
      </div>

      <div className="rounded-xl border border-white/[0.06] bg-white/[0.02] p-3.5">
        <p className="mb-2 text-[11px] uppercase tracking-[0.08em] text-ink-secondary">
          Slowest of {report.latency.samples} timed indexed queries ({formatInt(report.totalRowsInTable)} rows in table)
        </p>
        <table className="w-full text-xs">
          <thead>
            <tr className="text-left text-ink-muted">
              <th className="pb-1.5 font-medium">Query</th>
              <th className="pb-1.5 font-medium">Index</th>
              <th className="pb-1.5 text-right font-medium">Rows</th>
              <th className="pb-1.5 text-right font-medium">Time</th>
            </tr>
          </thead>
          <tbody>
            {probes.map((p, i) => (
              <tr key={i} className="border-t border-white/[0.04]">
                <td className="py-1.5 text-ink">{p.query}</td>
                <td className="py-1.5 font-mono text-ink-secondary">{p.accessPath}</td>
                <td className="py-1.5 text-right font-mono tabular-nums text-ink-secondary">{formatInt(p.rows)}</td>
                <td className="py-1.5 text-right font-mono tabular-nums text-ink">{formatMs(p.ms)}</td>
              </tr>
            ))}
          </tbody>
        </table>
      </div>

      <div className="flex flex-wrap items-center gap-x-4 gap-y-1 text-[11px] text-ink-secondary">
        <span>
          Audit entries written <span className="font-mono text-ink">{formatInt(report.auditEntriesWritten)}</span>
        </span>
        <span>
          Chain head <span className="font-mono text-ink">#{formatInt(report.auditHeadSequence)}</span>
        </span>
        <HashText value={report.auditHeadHash} label="chain head hash" />
      </div>
    </motion.div>
  );
}

export function BenchmarkPanel() {
  const { notifyDataChanged } = useInspector();
  const [count, setCount] = useState<CountOption>('100000');
  const [status, setStatus] = useState<BenchmarkStatus | null>(null);
  const [error, setError] = useState<unknown>(null);
  const [starting, setStarting] = useState(false);
  const [history, setHistory] = useState<BenchmarkRunSummary[]>([]);
  const lastPoll = useRef<number>(Date.now());
  const running = status !== null && !TERMINAL.has(status.status);
  const now = useNow(100, running);

  const loadHistory = useCallback(() => {
    api.benchmarkHistory().then(setHistory).catch(() => undefined);
  }, []);

  useEffect(() => {
    const controller = new AbortController();
    api
      .activeBenchmark(controller.signal)
      .then((active) => {
        if (active) setStatus(active);
      })
      .catch(() => undefined);
    loadHistory();
    return () => controller.abort();
  }, [loadHistory]);

  const jobId = status?.jobId;
  useEffect(() => {
    if (!jobId || !running) return;
    let cancelled = false;
    let timer: number | undefined;
    const controller = new AbortController();
    const poll = async () => {
      try {
        const next = await api.benchmarkStatus(jobId, controller.signal);
        if (cancelled) return;
        lastPoll.current = Date.now();
        setStatus(next);
        if (TERMINAL.has(next.status)) {
          loadHistory();
          notifyDataChanged();
          return;
        }
      } catch (e) {
        if (cancelled || (e instanceof DOMException && e.name === 'AbortError')) return;
        setError(e);
      }
      timer = window.setTimeout(poll, 400);
    };
    timer = window.setTimeout(poll, 300);
    return () => {
      cancelled = true;
      controller.abort();
      window.clearTimeout(timer);
    };
  }, [jobId, running, loadHistory, notifyDataChanged]);

  const start = async () => {
    setStarting(true);
    setError(null);
    try {
      const s = await api.startBenchmark(Number(count));
      lastPoll.current = Date.now();
      setStatus(s);
    } catch (e) {
      setError(e);
    } finally {
      setStarting(false);
    }
  };

  const report = status?.report ?? null;
  const ingesting = status?.status === 'SCORING' || status?.status === 'QUEUED' || status?.status === 'GENERATING';
  const liveElapsed = status ? (ingesting && status.startedAt ? status.elapsedMs + (now - lastPoll.current) : status.elapsedMs) : 0;
  const total = status?.totalTransactions ?? Number(count);
  const persistedPct = status ? (status.persisted / Math.max(1, total)) * 100 : 0;
  const scoredPct = status ? (status.scored / Math.max(1, total)) * 100 : 0;

  const elapsedState: BadgeState = report ? (report.sla.elapsedPassed ? 'pass' : 'fail') : running && liveElapsed > SLA.elapsedMs ? 'fail' : 'pending';
  const p95State: BadgeState = report ? (report.sla.p95Passed ? 'pass' : 'fail') : 'pending';

  return (
    <GlassCard lift={false} className="flex h-full flex-col">
      <CardHeader
        title="Synthetic Stress Test"
        subtitle="Generate, score and batch-persist synthetic transactions (~4% injected fraud), then time 50 indexed lookups"
        icon={<Rocket size={15} aria-hidden />}
      />
      <div className="space-y-5 p-5">
        <div className="flex flex-wrap items-center gap-3">
          <Segmented<CountOption>
            ariaLabel="Transactions to generate"
            layoutId="bench-count"
            size="md"
            value={count}
            onChange={setCount}
            options={COUNTS.map((c) => ({ value: c, label: formatCompact(Number(c)) }))}
          />
          <Button variant="primary" size="lg" loading={starting} disabled={running} onClick={start} icon={<Rocket size={16} aria-hidden />} className="flex-1 sm:flex-none">
            {running ? 'Benchmark running…' : `Run ${formatCompact(Number(count))} Synthetic Benchmark`}
          </Button>
        </div>

        <ErrorBanner error={error} />

        <div className="rounded-2xl border border-white/[0.08] bg-surface-sunken/60 p-4">
          <div className="flex items-center justify-between text-xs">
            <span className="flex items-center gap-2 text-ink-secondary">
              <Cpu size={13} aria-hidden />
              {status ? status.phase : 'Idle - ready to run'}
            </span>
            <span className="font-mono tabular-nums text-ink">
              {status ? `${formatInt(status.persisted)} / ${formatInt(total)}` : `0 / ${formatInt(total)}`}
            </span>
          </div>
          <div className="relative mt-3 h-3 overflow-hidden rounded-full bg-white/[0.05]" role="progressbar" aria-valuemin={0} aria-valuemax={100} aria-valuenow={Math.round(persistedPct)} aria-label="Rows persisted">
            <motion.div className="absolute inset-y-0 left-0 rounded-full bg-cyan-400/25" animate={{ width: `${scoredPct}%` }} transition={{ ease: 'linear', duration: 0.35 }} />
            <motion.div
              className="absolute inset-y-0 left-0 rounded-full"
              style={{ background: 'linear-gradient(90deg, #0891B2, #22D3EE)' }}
              animate={{ width: `${persistedPct}%` }}
              transition={{ ease: 'linear', duration: 0.35 }}
            />
            {running && <div className="absolute inset-0 animate-shimmer" style={{ backgroundImage: 'linear-gradient(90deg, transparent, rgba(255,255,255,0.12), transparent)', backgroundSize: '200% 100%' }} />}
          </div>
          <div className="mt-2 flex items-center gap-4 text-[11px] text-ink-muted">
            <span className="inline-flex items-center gap-1.5">
              <span className="h-2 w-2 rounded-sm bg-cyan-400/25" aria-hidden /> scored {formatDecimal(scoredPct, 0)}%
            </span>
            <span className="inline-flex items-center gap-1.5">
              <span className="h-2 w-2 rounded-sm bg-cyan-400" aria-hidden /> persisted {formatDecimal(persistedPct, 0)}%
            </span>
          </div>
          <div className="mt-4 grid grid-cols-2 gap-3">
            <div>
              <p className="text-[11px] uppercase tracking-[0.08em] text-ink-secondary">Elapsed</p>
              <p className="font-mono text-2xl font-semibold tabular-nums text-ink">{(liveElapsed / 1000).toFixed(1)} s</p>
            </div>
            <div>
              <p className="text-[11px] uppercase tracking-[0.08em] text-ink-secondary">Throughput</p>
              <p className="font-mono text-2xl font-semibold tabular-nums text-ink">
                {formatInt(report?.throughputTxPerSec ?? status?.throughputTxPerSec ?? 0)} <span className="text-sm text-ink-muted">tx/s</span>
              </p>
            </div>
          </div>
        </div>

        <div className="grid grid-cols-1 gap-3 sm:grid-cols-2">
          <SlaBadge state={elapsedState} label={`Ingestion < ${SLA.elapsedMs / 1000} s`} value={report ? formatMs(report.elapsedMs) : status ? formatMs(liveElapsed) : '-'} />
          <SlaBadge state={p95State} label={`p95 lookup < ${SLA.p95Ms} ms`} value={report ? formatMs(report.p95QueryLatencyMs) : '-'} />
        </div>

        {status?.status === 'FAILED' && <ErrorBanner error={status.error ?? 'Benchmark failed'} />}
        {report && <ReportView report={report} />}

        {history.length > 0 && (
          <div>
            <p className="mb-2 flex items-center gap-1.5 text-[11px] uppercase tracking-[0.08em] text-ink-secondary">
              <History size={12} aria-hidden /> Previous runs
            </p>
            <div className="overflow-x-auto rounded-xl border border-white/[0.06]">
              <table className="w-full min-w-[520px] text-xs">
                <thead>
                  <tr className="border-b border-white/[0.06] text-left text-ink-muted">
                    <th className="px-3 py-2 font-medium">Completed</th>
                    <th className="px-3 py-2 text-right font-medium">Tx</th>
                    <th className="px-3 py-2 text-right font-medium">Ingest</th>
                    <th className="px-3 py-2 text-right font-medium">tx/s</th>
                    <th className="px-3 py-2 text-right font-medium">p95</th>
                    <th className="px-3 py-2 font-medium">SLA</th>
                  </tr>
                </thead>
                <tbody>
                  {history.slice(0, 6).map((h) => (
                    <tr key={h.jobId} className="border-b border-white/[0.04] last:border-0">
                      <td className="px-3 py-2 text-ink-secondary">{formatDateTime(h.completedAt)}</td>
                      <td className="px-3 py-2 text-right font-mono tabular-nums text-ink">{formatCompact(h.totalTransactions)}</td>
                      <td className="px-3 py-2 text-right font-mono tabular-nums text-ink">{formatMs(h.elapsedMs)}</td>
                      <td className="px-3 py-2 text-right font-mono tabular-nums text-ink">{formatInt(h.throughputTxPerSec)}</td>
                      <td className="px-3 py-2 text-right font-mono tabular-nums text-ink">{formatMs(h.p95QueryLatencyMs)}</td>
                      <td className="px-3 py-2">
                        {h.slaPassed ? (
                          <span className="inline-flex items-center gap-1 text-ink">
                            <CheckCircle2 size={12} className="text-emerald-400" aria-hidden /> pass
                          </span>
                        ) : (
                          <span className="inline-flex items-center gap-1 text-ink">
                            <XCircle size={12} className="text-rose-400" aria-hidden /> fail
                          </span>
                        )}
                      </td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>
          </div>
        )}
      </div>
    </GlassCard>
  );
}

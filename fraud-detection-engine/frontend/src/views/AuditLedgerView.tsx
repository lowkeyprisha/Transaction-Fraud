import { AnimatePresence, motion } from 'framer-motion';
import { ArrowRight, ChevronLeft, ChevronRight, Link2, Lock, ShieldAlert, ShieldCheck, ShieldQuestion, Loader2 } from 'lucide-react';
import { useState } from 'react';
import { api } from '../api/client';
import type { AuditVerification } from '../api/types';
import { Button } from '../components/controls';
import { DecisionBadge } from '../components/DecisionBadge';
import { EmptyState, ErrorBanner, Skeleton } from '../components/Feedback';
import { GlassCard } from '../components/GlassCard';
import { HashText } from '../components/HashText';
import { useInspector } from '../components/inspector';
import { LatencyBadge } from '../components/LatencyBadge';
import { usePolling } from '../hooks/usePolling';
import { formatDateTime, formatInt, formatMs } from '../lib/format';
import { staggerContainer } from '../lib/motion';
import { cn } from '../lib/cn';

type VerifyState = { kind: 'idle' } | { kind: 'running' } | { kind: 'done'; result: AuditVerification } | { kind: 'error'; error: unknown };

function IntegrityPanel({ chainLength, headHash }: { chainLength: number; headHash: string | undefined }) {
  const { open } = useInspector();
  const [state, setState] = useState<VerifyState>({ kind: 'idle' });

  const verify = async () => {
    setState({ kind: 'running' });
    try {
      const result = await api.verifyAudit();
      setState({ kind: 'done', result });
    } catch (error) {
      setState({ kind: 'error', error });
    }
  };

  const result = state.kind === 'done' ? state.result : null;
  const tampered = result !== null && !result.valid;

  return (
    <GlassCard accent={tampered ? 'rose' : 'emerald'} lift={false} className="p-5">
      <div className="flex flex-wrap items-center gap-6">
        <div className="relative flex h-20 w-20 shrink-0 items-center justify-center">
          <AnimatePresence mode="wait">
            {state.kind === 'running' ? (
              <motion.div key="run" initial={{ opacity: 0 }} animate={{ opacity: 1 }} exit={{ opacity: 0 }}>
                <Loader2 size={40} className="animate-spin text-cyan-300" aria-hidden />
              </motion.div>
            ) : result ? (
              <motion.div
                key={result.valid ? 'ok' : 'bad'}
                initial={{ scale: 0.4, opacity: 0, rotate: -12 }}
                animate={result.valid ? { scale: 1, opacity: 1, rotate: 0 } : { scale: 1, opacity: 1, rotate: 0, x: [0, -6, 6, -4, 4, 0] }}
                transition={{ type: 'spring', stiffness: 260, damping: 14, x: { duration: 0.5, delay: 0.2 } }}
                className="relative"
              >
                <span
                  className="absolute inset-0 -m-3 animate-pulse-ring rounded-full"
                  style={{ backgroundColor: result.valid ? 'rgba(16,185,129,0.35)' : 'rgba(244,63,94,0.35)' }}
                  aria-hidden
                />
                {result.valid ? <ShieldCheck size={48} className="relative text-emerald-400" aria-hidden /> : <ShieldAlert size={48} className="relative text-rose-400" aria-hidden />}
              </motion.div>
            ) : (
              <motion.div key="idle" initial={{ opacity: 0 }} animate={{ opacity: 1 }}>
                <ShieldQuestion size={44} className="text-ink-muted" aria-hidden />
              </motion.div>
            )}
          </AnimatePresence>
        </div>
        <div className="min-w-0 flex-1">
          <p className="text-[11px] font-semibold uppercase tracking-[0.12em] text-ink-secondary">Ledger integrity</p>
          <h3 className="mt-1 text-xl font-semibold tracking-tight text-ink">
            {state.kind === 'running'
              ? `Recomputing ${formatInt(chainLength)} SHA-256 links…`
              : result
                ? result.valid
                  ? 'Chain intact - every hash recomputed and linked'
                  : `Tampering detected at sequence #${formatInt(result.brokenAtSequence ?? 0)}`
                : 'Not verified in this session'}
          </h3>
          <p className="mt-1 text-xs text-ink-secondary">
            {result
              ? result.valid
                ? `${formatInt(result.entriesVerified)} entries verified in ${formatMs(result.elapsedMs)} by streaming the ledger in sequence order.`
                : result.reason
              : 'Verification streams every entry, recomputes SHA-256(payload ‖ prevHash) and checks each link to its predecessor.'}
          </p>
          {state.kind === 'error' && <ErrorBanner error={state.error} className="mt-3" />}
        </div>
        <Button variant="primary" size="lg" loading={state.kind === 'running'} onClick={verify} icon={<ShieldCheck size={16} aria-hidden />}>
          Verify Ledger Integrity
        </Button>
      </div>

      <AnimatePresence>
        {tampered && result && (
          <motion.div initial={{ opacity: 0, height: 0 }} animate={{ opacity: 1, height: 'auto' }} exit={{ opacity: 0, height: 0 }} className="overflow-hidden">
            <div className="mt-5 grid grid-cols-1 gap-3 rounded-xl border border-rose-500/30 bg-rose-500/[0.06] p-4 text-xs md:grid-cols-3">
              <div>
                <p className="text-ink-muted">Broken entry</p>
                <p className="mt-0.5 font-mono text-ink">#{formatInt(result.brokenAtSequence ?? 0)}</p>
                {result.brokenTransactionId && (
                  <button type="button" className="mt-0.5 font-mono text-cyan-300 hover:underline" onClick={() => open(result.brokenTransactionId!)}>
                    {result.brokenTransactionId}
                  </button>
                )}
              </div>
              <div>
                <p className="text-ink-muted">Expected hash</p>
                <HashText value={result.expectedHash} head={12} tail={8} label="expected hash" />
              </div>
              <div>
                <p className="text-ink-muted">Stored hash</p>
                <HashText value={result.actualHash} head={12} tail={8} label="stored hash" />
              </div>
            </div>
          </motion.div>
        )}
      </AnimatePresence>

      <div className="mt-5 flex flex-wrap items-center gap-x-6 gap-y-2 border-t border-white/[0.06] pt-4 text-xs text-ink-secondary">
        <span className="inline-flex items-center gap-1.5">
          <Link2 size={13} aria-hidden /> Chain length <span className="font-mono text-ink">{formatInt(chainLength)}</span>
        </span>
        <span className="inline-flex items-center gap-1.5">
          Head <HashText value={result?.headHash ?? headHash} label="head hash" />
        </span>
        <span className="inline-flex items-center gap-1.5">
          <Lock size={13} aria-hidden /> Append-only: no update/delete API · MySQL triggers reject UPDATE and DELETE
        </span>
        {result && <span className="ml-auto text-ink-muted">Verified {formatDateTime(result.verifiedAt)}</span>}
      </div>
    </GlassCard>
  );
}

export function AuditLedgerView() {
  const { open, dataVersion } = useInspector();
  const [page, setPage] = useState(0);
  const size = 25;
  const { data, error, loading, refreshing, refresh } = usePolling((signal) => api.auditLogs(page, size, signal), 10_000, [page, dataVersion]);

  return (
    <motion.div className="space-y-5" initial="hidden" animate="show" variants={staggerContainer}>
      <IntegrityPanel chainLength={data?.totalElements ?? 0} headHash={data?.headHash} />

      <GlassCard lift={false}>
        <div className="flex flex-wrap items-center justify-between gap-3 border-b border-white/[0.06] px-5 py-4">
          <div>
            <h3 className="text-sm font-semibold text-ink">Immutable Audit Ledger</h3>
            <p className="mt-0.5 text-xs text-ink-secondary">
              Newest first · <span className="font-mono">current_hash = SHA-256(payload ‖ prev_hash)</span>
            </p>
          </div>
          <LatencyBadge ms={data?.queryTimeMs} label="Query time" detail="Keyset page over idx_audit_seq" />
        </div>

        {error ? (
          <div className="p-5">
            <ErrorBanner error={error} onRetry={refresh} />
          </div>
        ) : null}

        <div className={cn('overflow-x-auto transition-opacity duration-300', refreshing && 'opacity-70')}>
          <table className="w-full min-w-[980px] text-left font-mono text-xs">
            <thead>
              <tr className="border-b border-white/[0.06] font-sans text-[11px] uppercase tracking-[0.08em] text-ink-secondary">
                <th className="px-5 py-3 text-right font-medium">Seq #</th>
                <th className="px-3 py-3 font-medium">Logged at</th>
                <th className="px-3 py-3 font-medium">tx_id</th>
                <th className="px-3 py-3 font-medium">Decision</th>
                <th className="px-3 py-3 text-right font-medium">Score</th>
                <th className="px-5 py-3 font-medium">prev_hash → current_hash</th>
              </tr>
            </thead>
            <tbody>
              {loading && !data
                ? Array.from({ length: 10 }, (_, i) => (
                    <tr key={i} className="border-b border-white/[0.04]">
                      <td colSpan={6} className="px-5 py-3">
                        <Skeleton className="h-5 w-full" />
                      </td>
                    </tr>
                  ))
                : data?.content.map((entry, i) => (
                    <motion.tr
                      key={entry.id}
                      initial={{ opacity: 0 }}
                      animate={{ opacity: 1, transition: { delay: Math.min(i, 20) * 0.015 } }}
                      className="border-b border-white/[0.04] transition-colors hover:bg-white/[0.025]"
                    >
                      <td className="px-5 py-2.5 text-right tabular-nums text-ink">{formatInt(entry.sequenceNum)}</td>
                      <td className="whitespace-nowrap px-3 py-2.5 tabular-nums text-ink-secondary">{formatDateTime(entry.loggedAt)}</td>
                      <td className="px-3 py-2.5">
                        <button type="button" onClick={() => open(entry.transactionId)} className="text-cyan-300 hover:underline focus:outline-none focus-visible:underline">
                          {entry.transactionId}
                        </button>
                      </td>
                      <td className="px-3 py-2.5 font-sans">
                        <DecisionBadge decision={entry.decision} />
                      </td>
                      <td className="px-3 py-2.5 text-right tabular-nums text-ink">{entry.riskScore}</td>
                      <td className="px-5 py-2.5">
                        <span className="inline-flex items-center gap-2">
                          <HashText value={entry.prevHash} label="previous hash" />
                          <ArrowRight size={12} className="text-ink-muted" aria-hidden />
                          <HashText value={entry.currentHash} label="current hash" />
                        </span>
                      </td>
                    </motion.tr>
                  ))}
            </tbody>
          </table>
          {data && data.content.length === 0 && <EmptyState title="The ledger is empty" description="Every scored transaction appends one hash-linked entry." />}
        </div>

        {data && data.totalElements > 0 && (
          <div className="flex items-center justify-between px-5 py-3.5 text-xs text-ink-secondary">
            <span>
              Page {formatInt(page + 1)} of {formatInt(data.totalPages)} · {formatInt(data.totalElements)} entries
            </span>
            <div className="flex gap-1">
              <Button size="sm" variant="secondary" disabled={page === 0} onClick={() => setPage((p) => Math.max(0, p - 1))} aria-label="Newer entries" icon={<ChevronLeft size={14} aria-hidden />} />
              <Button size="sm" variant="secondary" disabled={page + 1 >= data.totalPages} onClick={() => setPage((p) => p + 1)} aria-label="Older entries" icon={<ChevronRight size={14} aria-hidden />} />
            </div>
          </div>
        )}
      </GlassCard>
    </motion.div>
  );
}

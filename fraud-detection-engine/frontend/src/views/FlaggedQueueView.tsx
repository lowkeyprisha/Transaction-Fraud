import { AnimatePresence, motion } from 'framer-motion';
import { ChevronLeft, ChevronRight, Database, Filter, Search, SlidersHorizontal, X } from 'lucide-react';
import { useEffect, useMemo, useState } from 'react';
import { api } from '../api/client';
import type { FlaggedQuery, FlaggedSort } from '../api/types';
import { Button, Field, SelectInput, Segmented, Slider, TextInput } from '../components/controls';
import { DecisionBadge } from '../components/DecisionBadge';
import { EmptyState, ErrorBanner, Skeleton } from '../components/Feedback';
import { GlassCard } from '../components/GlassCard';
import { useInspector } from '../components/inspector';
import { LatencyBadge } from '../components/LatencyBadge';
import { RuleChips } from '../components/RuleChips';
import { useDebounced } from '../hooks/useDebounced';
import { usePolling } from '../hooks/usePolling';
import { DECISION_COLORS, RULE_ORDER, ruleLabel } from '../lib/domain';
import { formatDateTime, formatInt, formatMoney } from '../lib/format';
import { cn } from '../lib/cn';

type DecisionFilter = 'ALL' | 'REVIEW' | 'BLOCK';

const PAGE_SIZES = [25, 50, 100];

function ScoreCell({ score, decision }: { score: number; decision: keyof typeof DECISION_COLORS }) {
  return (
    <div className="flex items-center gap-2">
      <span className="w-7 text-right font-mono text-xs tabular-nums text-ink">{score}</span>
      <span className="h-1.5 w-16 overflow-hidden rounded-full bg-white/[0.06]" aria-hidden>
        <span className="block h-full rounded-r-[3px]" style={{ width: `${score}%`, backgroundColor: DECISION_COLORS[decision] }} />
      </span>
    </div>
  );
}

export function FlaggedQueueView() {
  const { open, dataVersion } = useInspector();
  const [search, setSearch] = useState('');
  const [decision, setDecision] = useState<DecisionFilter>('ALL');
  const [minScore, setMinScore] = useState(0);
  const [rule, setRule] = useState('');
  const [accountId, setAccountId] = useState('');
  const [sort, setSort] = useState<FlaggedSort>('RECENT');
  const [page, setPage] = useState(0);
  const [size, setSize] = useState(25);

  const debouncedSearch = useDebounced(search.trim(), 300);
  const debouncedAccount = useDebounced(accountId.trim(), 300);
  const debouncedMinScore = useDebounced(minScore, 200);

  const query: FlaggedQuery = useMemo(
    () => ({
      decision: decision === 'ALL' ? undefined : decision,
      minScore: debouncedMinScore > 0 ? debouncedMinScore : undefined,
      rule: rule || undefined,
      accountId: debouncedAccount || undefined,
      search: debouncedSearch || undefined,
      sort,
      page,
      size,
      explain: true,
    }),
    [decision, debouncedMinScore, rule, debouncedAccount, debouncedSearch, sort, page, size],
  );

  useEffect(() => setPage(0), [decision, debouncedMinScore, rule, debouncedAccount, debouncedSearch, sort, size]);

  const key = JSON.stringify(query);
  const { data, error, loading, refreshing, refresh } = usePolling((signal) => api.flagged(query, signal), 0, [key, dataVersion]);

  const activeFilters = [decision !== 'ALL', minScore > 0, rule !== '', accountId.trim() !== '', search.trim() !== ''].filter(Boolean).length;

  const reset = () => {
    setSearch('');
    setDecision('ALL');
    setMinScore(0);
    setRule('');
    setAccountId('');
    setSort('RECENT');
  };

  return (
    <div className="space-y-5">
      <GlassCard lift={false} className="p-5">
        <div className="flex flex-wrap items-end gap-4">
          <Field label="Search" className="min-w-[220px] flex-1">
            {(id) => (
              <div className="relative">
                <Search size={15} className="pointer-events-none absolute left-3 top-1/2 -translate-y-1/2 text-ink-muted" aria-hidden />
                <TextInput id={id} value={search} onChange={(e) => setSearch(e.target.value)} placeholder="Transaction ID, account or merchant prefix…" className="pl-9" />
              </div>
            )}
          </Field>
          <Field label="Decision">
            {() => (
              <Segmented<DecisionFilter>
                ariaLabel="Decision"
                layoutId="flagged-decision"
                size="md"
                value={decision}
                onChange={setDecision}
                options={[
                  { value: 'ALL', label: 'All flagged' },
                  { value: 'REVIEW', label: 'Review' },
                  { value: 'BLOCK', label: 'Block' },
                ]}
              />
            )}
          </Field>
          <Field label="Rule" className="w-[190px]">
            {(id) => (
              <SelectInput id={id} value={rule} onChange={(e) => setRule(e.target.value)}>
                <option value="">Any rule</option>
                {RULE_ORDER.map((r) => (
                  <option key={r} value={r}>
                    {ruleLabel(r)}
                  </option>
                ))}
              </SelectInput>
            )}
          </Field>
          <Field label="Account" className="w-[170px]">
            {(id) => <TextInput id={id} value={accountId} onChange={(e) => setAccountId(e.target.value)} placeholder="ACC-…" className="font-mono" />}
          </Field>
          <Field label={`Min score · ${minScore}`} className="w-[170px]">
            {() => (
              <div className="flex h-10 items-center">
                <Slider label="Minimum risk score" value={minScore} min={0} max={100} onChange={setMinScore} />
              </div>
            )}
          </Field>
          <Field label="Sort">
            {() => (
              <Segmented<FlaggedSort>
                ariaLabel="Sort"
                layoutId="flagged-sort"
                size="md"
                value={sort}
                onChange={setSort}
                options={[
                  { value: 'RECENT', label: 'Newest' },
                  { value: 'SCORE', label: 'Highest score' },
                ]}
              />
            )}
          </Field>
          {activeFilters > 0 && (
            <Button variant="ghost" size="md" icon={<X size={14} aria-hidden />} onClick={reset}>
              Clear {activeFilters}
            </Button>
          )}
        </div>
      </GlassCard>

      <GlassCard lift={false}>
        <div className="flex flex-wrap items-center justify-between gap-3 border-b border-white/[0.06] px-5 py-4">
          <div className="flex items-center gap-3">
            <Filter size={15} className="text-ink-muted" aria-hidden />
            <span className="text-sm text-ink">
              {data ? (
                <>
                  <span className="font-semibold">{formatInt(data.totalElements)}</span>
                  <span className="text-ink-secondary"> flagged transactions match</span>
                </>
              ) : (
                <span className="text-ink-secondary">Loading queue…</span>
              )}
            </span>
          </div>
          <div className="flex flex-wrap items-center gap-2">
            {data && (
              <span className="inline-flex items-center gap-1.5 rounded-full border border-white/[0.08] bg-white/[0.03] px-2.5 py-1 text-[11px] text-ink-secondary" title={`Planned access path: ${data.accessPath}`}>
                <Database size={12} aria-hidden />
                index <span className="font-mono text-ink">{data.explainedKey ?? data.accessPath}</span>
              </span>
            )}
            <LatencyBadge ms={data?.queryTimeMs} label="Query time" detail="Page + count query time measured server-side" />
          </div>
        </div>

        {error ? (
          <div className="p-5">
            <ErrorBanner error={error} onRetry={refresh} />
          </div>
        ) : null}

        <div className={cn('overflow-x-auto transition-opacity duration-300', refreshing && 'opacity-70')}>
          <table className="w-full min-w-[960px] text-left text-sm">
            <thead>
              <tr className="border-b border-white/[0.06] text-[11px] uppercase tracking-[0.08em] text-ink-secondary">
                <th className="px-5 py-3 font-medium">Event time</th>
                <th className="px-3 py-3 font-medium">Transaction</th>
                <th className="px-3 py-3 font-medium">Account</th>
                <th className="px-3 py-3 font-medium">Merchant</th>
                <th className="px-3 py-3 text-right font-medium">Amount</th>
                <th className="px-3 py-3 font-medium">Geo</th>
                <th className="px-3 py-3 font-medium">Score</th>
                <th className="px-3 py-3 font-medium">Decision</th>
                <th className="px-5 py-3 font-medium">Rules</th>
              </tr>
            </thead>
            <tbody>
              {loading && !data
                ? Array.from({ length: 8 }, (_, i) => (
                    <tr key={i} className="border-b border-white/[0.04]">
                      <td colSpan={9} className="px-5 py-3">
                        <Skeleton className="h-5 w-full" />
                      </td>
                    </tr>
                  ))
                : (
                  <AnimatePresence initial={false} mode="popLayout">
                    {data?.content.map((tx, i) => (
                      <motion.tr
                        key={tx.id}
                        layout="position"
                        initial={{ opacity: 0, y: 6 }}
                        animate={{ opacity: 1, y: 0, transition: { delay: Math.min(i, 20) * 0.012 } }}
                        exit={{ opacity: 0 }}
                        onClick={() => open(tx.id)}
                        onKeyDown={(e) => {
                          if (e.key === 'Enter' || e.key === ' ') {
                            e.preventDefault();
                            open(tx.id);
                          }
                        }}
                        tabIndex={0}
                        className="cursor-pointer border-b border-white/[0.04] transition-colors hover:bg-white/[0.03] focus:bg-white/[0.04] focus:outline-none"
                      >
                        <td className="whitespace-nowrap px-5 py-2.5 font-mono text-xs tabular-nums text-ink-secondary">{formatDateTime(tx.createdAt)}</td>
                        <td className="px-3 py-2.5 font-mono text-xs text-ink">{tx.id}</td>
                        <td className="px-3 py-2.5 font-mono text-xs text-ink">{tx.accountId}</td>
                        <td className="px-3 py-2.5 text-xs">
                          <span className="block text-ink">{tx.merchantId}</span>
                          <span className="block text-[11px] text-ink-muted">{tx.merchantCategory.replace(/_/g, ' ')}</span>
                        </td>
                        <td className="whitespace-nowrap px-3 py-2.5 text-right font-mono text-xs tabular-nums text-ink">{formatMoney(tx.amount, tx.currency)}</td>
                        <td className="px-3 py-2.5 font-mono text-xs text-ink-secondary">{tx.countryCode}</td>
                        <td className="px-3 py-2.5">
                          <ScoreCell score={tx.riskScore} decision={tx.decision} />
                        </td>
                        <td className="px-3 py-2.5">
                          <DecisionBadge decision={tx.decision} />
                        </td>
                        <td className="px-5 py-2.5">
                          <RuleChips rules={tx.triggeredRules} />
                        </td>
                      </motion.tr>
                    ))}
                  </AnimatePresence>
                )}
            </tbody>
          </table>
          {data && data.content.length === 0 && (
            <EmptyState
              icon={<SlidersHorizontal size={18} aria-hidden />}
              title="No flagged transactions match these filters"
              description="Loosen the filters, or run the 100K synthetic benchmark to populate the queue."
            />
          )}
        </div>

        {data && data.totalElements > 0 && (
          <div className="flex flex-wrap items-center justify-between gap-3 px-5 py-3.5 text-xs text-ink-secondary">
            <div className="flex items-center gap-2 whitespace-nowrap">
              Rows per page
              <SelectInput value={size} onChange={(e) => setSize(Number(e.target.value))} className="h-8 w-[76px] py-0 text-xs" aria-label="Rows per page">
                {PAGE_SIZES.map((s) => (
                  <option key={s} value={s}>
                    {s}
                  </option>
                ))}
              </SelectInput>
            </div>
            <div className="flex items-center gap-3">
              <span>
                {formatInt(data.page * data.size + 1)}-{formatInt(Math.min((data.page + 1) * data.size, data.totalElements))} of {formatInt(data.totalElements)}
              </span>
              <div className="flex gap-1">
                <Button size="sm" variant="secondary" disabled={page === 0} onClick={() => setPage((p) => Math.max(0, p - 1))} aria-label="Previous page" icon={<ChevronLeft size={14} aria-hidden />} />
                <Button size="sm" variant="secondary" disabled={page + 1 >= data.totalPages} onClick={() => setPage((p) => p + 1)} aria-label="Next page" icon={<ChevronRight size={14} aria-hidden />} />
              </div>
            </div>
          </div>
        )}
      </GlassCard>
    </div>
  );
}

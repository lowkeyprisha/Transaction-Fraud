import { motion } from 'framer-motion';
import { Activity, BellRing, Boxes, Database, Fingerprint, Gauge, Layers, ListChecks, PieChart as PieIcon, ShieldAlert, Timer, Zap } from 'lucide-react';
import { useMemo } from 'react';
import { Area, AreaChart, Bar, BarChart, CartesianGrid, Cell, Pie, PieChart, ResponsiveContainer, Tooltip, XAxis, YAxis } from 'recharts';
import { api } from '../api/client';
import type { AnalyticsSummary, TransactionSummary } from '../api/types';
import { ChartCard, DataTable } from '../components/ChartCard';
import { ChartTooltipBox, LegendItem } from '../components/ChartTooltip';
import { DecisionBadge, DecisionIcon } from '../components/DecisionBadge';
import { EmptyState, ErrorBanner, Skeleton } from '../components/Feedback';
import { CardHeader, GlassCard } from '../components/GlassCard';
import { HashText } from '../components/HashText';
import { useInspector } from '../components/inspector';
import { KpiCard } from '../components/KpiCard';
import { RuleChips } from '../components/RuleChips';
import { usePolling } from '../hooks/usePolling';
import { useNow } from '../hooks/useNow';
import { CHART, DECISION_COLORS, DECISION_LABELS, RULE_ORDER, SERIES, SLA, ruleLabel } from '../lib/domain';
import { formatCompact, formatDecimal, formatHourBucket, formatInt, formatMoney, formatMs, timeAgo } from '../lib/format';
import { staggerContainer } from '../lib/motion';

/* Recharts passes these to custom tooltip content. */
interface TooltipProps<T> {
  active?: boolean;
  payload?: Array<{ payload: T }>;
}

function TierTooltip({ active, payload }: TooltipProps<{ decision: keyof typeof DECISION_COLORS; count: number; pct: number }>) {
  if (!active || !payload?.length) return null;
  const p = payload[0].payload;
  return (
    <ChartTooltipBox
      title={DECISION_LABELS[p.decision]}
      rows={[{ name: `${formatDecimal(p.pct, 2)}% of scored`, value: formatInt(p.count), color: DECISION_COLORS[p.decision], key: 'rect' }]}
    />
  );
}

interface RuleRow {
  rule: string;
  label: string;
  flagged: number;
  soft: number;
  hits: number;
}

function RuleTooltip({ active, payload }: TooltipProps<RuleRow>) {
  if (!active || !payload?.length) return null;
  const p = payload[0].payload;
  return (
    <ChartTooltipBox
      title={p.label}
      rows={[
        { name: 'on flagged tx', value: formatInt(p.flagged), color: SERIES[0], key: 'rect' },
        { name: 'soft signal (approved)', value: formatInt(p.soft), color: SERIES[1], key: 'rect' },
      ]}
      footer={`${formatInt(p.hits)} total hits`}
    />
  );
}

interface VolumeRow {
  bucket: string;
  label: string;
  total: number;
  flagged: number;
  blocked: number;
}

function VolumeTooltip({ active, payload }: TooltipProps<VolumeRow>) {
  if (!active || !payload?.length) return null;
  const p = payload[0].payload;
  return (
    <ChartTooltipBox
      title={`${p.label} UTC`}
      rows={[
        { name: 'scored', value: formatInt(p.total), color: SERIES[0] },
        { name: 'flagged', value: formatInt(p.flagged), color: SERIES[1] },
      ]}
      footer={`${formatInt(p.blocked)} blocked · ${p.total ? formatDecimal((p.flagged / p.total) * 100, 1) : '0.0'}% flagged`}
    />
  );
}

function RiskTierChart({ summary }: { summary: AnalyticsSummary }) {
  const tiers = summary.riskTiers;
  return (
    <div className="grid grid-cols-1 items-center gap-4 sm:grid-cols-[minmax(0,1fr),minmax(0,1fr)]">
      <div className="relative h-[220px]">
        <ResponsiveContainer width="100%" height="100%">
          <PieChart>
            <Pie
              data={tiers}
              dataKey="count"
              nameKey="decision"
              innerRadius="64%"
              outerRadius="92%"
              startAngle={90}
              endAngle={-270}
              minAngle={3}
              stroke={CHART.surface}
              strokeWidth={2}
              isAnimationActive
              animationDuration={900}
            >
              {tiers.map((t) => (
                <Cell key={t.decision} fill={DECISION_COLORS[t.decision]} />
              ))}
            </Pie>
            <Tooltip content={<TierTooltip />} />
          </PieChart>
        </ResponsiveContainer>
        <div className="pointer-events-none absolute inset-0 flex flex-col items-center justify-center">
          <span className="text-2xl font-semibold tracking-tight text-ink">{formatCompact(summary.totalTransactions)}</span>
          <span className="text-[11px] text-ink-secondary">scored</span>
        </div>
      </div>
      <ul className="space-y-2.5 pr-3">
        {tiers.map((t) => (
          <li key={t.decision} className="flex items-center justify-between gap-3 rounded-xl border border-white/[0.06] bg-white/[0.02] px-3 py-2.5">
            <span className="flex items-center gap-2 text-sm text-ink">
              <span className="h-2.5 w-2.5 rounded-[3px]" style={{ backgroundColor: DECISION_COLORS[t.decision] }} aria-hidden />
              <DecisionIcon decision={t.decision} size={14} />
              {DECISION_LABELS[t.decision]}
            </span>
            <span className="text-right">
              <span className="block font-mono text-sm tabular-nums text-ink">{formatInt(t.count)}</span>
              <span className="block text-[11px] text-ink-secondary">{formatDecimal(t.pct, 2)}%</span>
            </span>
          </li>
        ))}
        <li className="px-1 text-[11px] text-ink-muted">Bands: 0-39 approve · 40-69 review · 70-100 block</li>
      </ul>
    </div>
  );
}

function RuleHitsChart({ rows }: { rows: RuleRow[] }) {
  return (
    <div className="h-[244px]">
      <ResponsiveContainer width="100%" height="100%">
        <BarChart data={rows} layout="vertical" margin={{ top: 4, right: 16, bottom: 4, left: 4 }} barGap={2} barCategoryGap="28%">
          <CartesianGrid horizontal={false} stroke={CHART.grid} />
          <XAxis type="number" tickFormatter={(v: number) => formatCompact(v)} tick={{ fill: CHART.textSecondary, fontSize: 11 }} axisLine={{ stroke: CHART.baseline }} tickLine={false} />
          <YAxis type="category" dataKey="label" width={150} tick={{ fill: CHART.textPrimary, fontSize: 12 }} axisLine={false} tickLine={false} />
          <Tooltip content={<RuleTooltip />} cursor={{ fill: 'rgba(255,255,255,0.04)', stroke: 'none' }} />
          <Bar dataKey="flagged" name="On flagged tx" fill={SERIES[0]} barSize={11} radius={[0, 4, 4, 0]} animationDuration={900} />
          <Bar dataKey="soft" name="Soft signal" fill={SERIES[1]} barSize={11} radius={[0, 4, 4, 0]} animationDuration={900} />
        </BarChart>
      </ResponsiveContainer>
    </div>
  );
}

function VolumeChart({ rows }: { rows: VolumeRow[] }) {
  return (
    <div className="h-[244px]">
      <ResponsiveContainer width="100%" height="100%">
        <AreaChart data={rows} margin={{ top: 8, right: 16, bottom: 0, left: 0 }}>
          <defs>
            <linearGradient id="vol-total" x1="0" y1="0" x2="0" y2="1">
              <stop offset="0%" stopColor={SERIES[0]} stopOpacity={0.22} />
              <stop offset="100%" stopColor={SERIES[0]} stopOpacity={0.02} />
            </linearGradient>
            <linearGradient id="vol-flagged" x1="0" y1="0" x2="0" y2="1">
              <stop offset="0%" stopColor={SERIES[1]} stopOpacity={0.2} />
              <stop offset="100%" stopColor={SERIES[1]} stopOpacity={0.02} />
            </linearGradient>
          </defs>
          <CartesianGrid vertical={false} stroke={CHART.grid} />
          <XAxis
            dataKey="label"
            interval={23}
            tick={{ fill: CHART.textSecondary, fontSize: 11 }}
            tickFormatter={(v: string) => v.split(' ').slice(0, 2).join(' ')}
            axisLine={{ stroke: CHART.baseline }}
            tickLine={false}
            minTickGap={12}
          />
          <YAxis tickFormatter={(v: number) => formatCompact(v)} tick={{ fill: CHART.textSecondary, fontSize: 11 }} axisLine={false} tickLine={false} width={44} />
          <Tooltip content={<VolumeTooltip />} cursor={{ stroke: 'rgba(255,255,255,0.35)', strokeWidth: 1 }} />
          <Area type="monotone" dataKey="total" stroke={SERIES[0]} strokeWidth={2} fill="url(#vol-total)" activeDot={{ r: 4, stroke: CHART.surface, strokeWidth: 2 }} animationDuration={900} />
          <Area type="monotone" dataKey="flagged" stroke={SERIES[1]} strokeWidth={2} fill="url(#vol-flagged)" activeDot={{ r: 4, stroke: CHART.surface, strokeWidth: 2 }} animationDuration={900} />
        </AreaChart>
      </ResponsiveContainer>
    </div>
  );
}

function AlertFeed({ alerts }: { alerts: TransactionSummary[] }) {
  const { open } = useInspector();
  const now = useNow(15_000);
  if (alerts.length === 0) {
    return <EmptyState title="No high-risk alerts yet" description="Score a transaction in the Simulator or run the 100K benchmark to populate the queue." />;
  }
  return (
    <motion.ul className="divide-y divide-white/[0.05]" initial="hidden" animate="show" variants={staggerContainer}>
      {alerts.map((a) => (
        <motion.li key={a.id} variants={{ hidden: { opacity: 0, x: 12 }, show: { opacity: 1, x: 0 } }}>
          <button
            type="button"
            onClick={() => open(a.id)}
            className="group flex w-full items-center gap-3 px-5 py-3 text-left transition-colors hover:bg-white/[0.03] focus:outline-none focus-visible:bg-white/[0.04]"
          >
            <span
              className="flex h-9 w-9 shrink-0 items-center justify-center rounded-xl border"
              style={{ borderColor: `${DECISION_COLORS[a.decision]}4D`, backgroundColor: `${DECISION_COLORS[a.decision]}14` }}
            >
              <DecisionIcon decision={a.decision} size={16} />
            </span>
            <span className="min-w-0 flex-1">
              <span className="flex items-center gap-2">
                <span className="truncate font-mono text-xs text-ink">{a.accountId}</span>
                <span className="text-[11px] text-ink-muted">{timeAgo(a.createdAt, now)}</span>
              </span>
              <span className="mt-1 block">
                <RuleChips rules={a.triggeredRules} max={2} />
              </span>
            </span>
            <span className="shrink-0 text-right">
              <span className="block text-sm font-medium text-ink">{formatMoney(a.amount, a.currency)}</span>
              <span className="block font-mono text-[11px] text-ink-secondary">score {a.riskScore}</span>
            </span>
          </button>
        </motion.li>
      ))}
    </motion.ul>
  );
}

function EngineStrip({ summary }: { summary: AnalyticsSummary }) {
  const e = summary.engine;
  const items = [
    { icon: <Boxes size={14} aria-hidden />, label: 'Accounts in sliding-window cache', value: formatInt(e.cachedAccounts) },
    { icon: <Layers size={14} aria-hidden />, label: 'Duplicate fingerprints', value: formatInt(e.cachedFingerprints) },
    { icon: <Database size={14} aria-hidden />, label: 'Audit chain length', value: formatInt(e.auditChainLength) },
    { icon: <ListChecks size={14} aria-hidden />, label: 'Rules enabled', value: `${e.rulesEnabled} / ${e.rulesTotal}` },
  ];
  return (
    <GlassCard lift={false} className="flex flex-wrap items-center gap-x-8 gap-y-3 px-5 py-4">
      {items.map((i) => (
        <div key={i.label} className="flex items-center gap-2.5">
          <span className="text-ink-muted">{i.icon}</span>
          <span className="text-xs text-ink-secondary">{i.label}</span>
          <span className="font-mono text-sm text-ink">{i.value}</span>
        </div>
      ))}
      <div className="flex items-center gap-2.5">
        <Fingerprint size={14} className="text-ink-muted" aria-hidden />
        <span className="text-xs text-ink-secondary">Chain head</span>
        <HashText value={e.auditHeadHash} label="chain head hash" />
      </div>
      <div className="ml-auto text-[11px] text-ink-muted">Summary served from rollups in {formatMs(summary.queryTimeMs)}</div>
    </GlassCard>
  );
}

function OverviewSkeleton() {
  return (
    <div className="space-y-5">
      <div className="grid grid-cols-1 gap-5 sm:grid-cols-2 xl:grid-cols-4">
        {Array.from({ length: 4 }, (_, i) => (
          <Skeleton key={i} className="h-[148px] rounded-2xl" />
        ))}
      </div>
      <div className="grid grid-cols-1 gap-5 xl:grid-cols-2">
        <Skeleton className="h-[300px] rounded-2xl" />
        <Skeleton className="h-[300px] rounded-2xl" />
      </div>
    </div>
  );
}

export function OverviewView() {
  const { dataVersion } = useInspector();
  const { data: summary, error, loading, refreshing, refresh } = usePolling((signal) => api.summary(signal), 5000, [dataVersion]);

  const ruleRows: RuleRow[] = useMemo(() => {
    if (!summary) return [];
    const byRule = new Map(summary.ruleHits.map((r) => [r.rule, r]));
    return RULE_ORDER.map((rule) => {
      const hit = byRule.get(rule);
      const hits = hit?.hits ?? 0;
      const flagged = hit?.flaggedHits ?? 0;
      return { rule, label: ruleLabel(rule), flagged, soft: Math.max(0, hits - flagged), hits };
    });
  }, [summary]);

  const volumeRows: VolumeRow[] = useMemo(
    () => (summary?.timeSeries ?? []).map((b) => ({ ...b, label: formatHourBucket(b.bucket) })),
    [summary],
  );

  if (loading && !summary) return <OverviewSkeleton />;
  if (!summary) return <ErrorBanner error={error ?? new Error('No data')} onRetry={refresh} />;

  const perf = summary.performance;
  const p95 = perf.lastBenchmarkP95Ms ?? (perf.liveQuerySamples > 0 ? perf.liveQueryP95Ms : null);

  return (
    <motion.div className="space-y-5" initial="hidden" animate="show" variants={staggerContainer}>
      {error ? <ErrorBanner error={error} onRetry={refresh} /> : null}
      <div className="grid grid-cols-1 gap-5 sm:grid-cols-2 xl:grid-cols-4">
        <KpiCard
          label="Total Scored"
          value={summary.totalTransactions}
          format={(v) => formatInt(v)}
          icon={<Activity size={16} aria-hidden />}
          accent="cyan"
          caption={`Average risk score ${formatDecimal(summary.avgRiskScore, 1)}`}
          footer={
            <span className="flex flex-wrap gap-x-3 gap-y-1">
              {(['APPROVE', 'REVIEW', 'BLOCK'] as const).map((d) => (
                <span key={d} className="inline-flex items-center gap-1">
                  <DecisionIcon decision={d} size={12} />
                  {formatCompact(d === 'APPROVE' ? summary.approvedCount : d === 'REVIEW' ? summary.reviewCount : summary.blockedCount)}
                </span>
              ))}
            </span>
          }
        />
        <KpiCard
          label="Flagged Rate"
          value={summary.flaggedRatePct}
          format={(v) => `${v.toFixed(2)}%`}
          icon={<ShieldAlert size={16} aria-hidden />}
          accent="rose"
          caption={`${formatInt(summary.flaggedCount)} flagged for review or block`}
          footer={`${formatInt(summary.blockedCount)} blocked outright`}
        />
        <KpiCard
          label="Peak Throughput"
          value={perf.peakThroughputTxPerSec}
          format={(v) => `${formatInt(v)} tx/s`}
          icon={<Zap size={16} aria-hidden />}
          accent="emerald"
          caption={
            perf.lastBenchmarkTransactions
              ? `Last run: ${formatInt(perf.lastBenchmarkTransactions)} tx in ${formatMs(perf.lastBenchmarkElapsedMs)}`
              : 'Run the 100K benchmark to measure'
          }
          footer={
            perf.lastBenchmarkElapsedMs !== null ? (
              <span className="inline-flex items-center gap-1.5">
                <Timer size={12} aria-hidden /> Target 100K &lt; {SLA.elapsedMs / 1000} s{' '}
                {perf.lastBenchmarkSlaPassed ? <span className="text-emerald-300">· passed</span> : <span className="text-rose-300">· missed</span>}
              </span>
            ) : (
              'No benchmark recorded yet'
            )
          }
        />
        <KpiCard
          label="p95 Query Latency"
          value={p95}
          format={(v) => `${v.toFixed(v < 10 ? 2 : 1)} ms`}
          icon={<Gauge size={16} aria-hidden />}
          accent="amber"
          caption={perf.liveQuerySamples > 0 ? `Live p95 ${formatMs(perf.liveQueryP95Ms)} over ${formatInt(perf.liveQuerySamples)} queries` : 'Indexed flagged-queue lookups'}
          footer={
            p95 !== null ? (
              <span className="inline-flex items-center gap-1.5">
                Target p95 &lt; {SLA.p95Ms} ms {p95 < SLA.p95Ms ? <span className="text-emerald-300">· within SLA</span> : <span className="text-rose-300">· over SLA</span>}
              </span>
            ) : (
              'No measurements yet'
            )
          }
        />
      </div>

      <div className="grid grid-cols-1 gap-5 xl:grid-cols-5">
        <ChartCard
          id="tiers"
          className="xl:col-span-2"
          title="Risk Tier Distribution"
          subtitle="Share of all scored transactions by decision"
          icon={<PieIcon size={15} aria-hidden />}
          refreshing={refreshing}
          chart={<RiskTierChart summary={summary} />}
          table={
            <DataTable
              columns={['Decision', 'Transactions', 'Share']}
              rows={summary.riskTiers.map((t) => [<DecisionBadge key={t.decision} decision={t.decision} />, formatInt(t.count), `${formatDecimal(t.pct, 2)}%`])}
            />
          }
        />
        <ChartCard
          id="rules"
          className="xl:col-span-3"
          title="Fraud Hits by Rule"
          subtitle="Rule triggers, split by whether the transaction ended up flagged"
          icon={<ListChecks size={15} aria-hidden />}
          refreshing={refreshing}
          legend={
            <>
              <LegendItem color={SERIES[0]} label="On flagged transactions" />
              <LegendItem color={SERIES[1]} label="Soft signal on approved transactions" />
            </>
          }
          chart={<RuleHitsChart rows={ruleRows} />}
          table={
            <DataTable
              columns={['Rule', 'On flagged', 'Soft signal', 'Total']}
              rows={ruleRows.map((r) => [r.label, formatInt(r.flagged), formatInt(r.soft), formatInt(r.hits)])}
            />
          }
        />
      </div>

      <div className="grid grid-cols-1 gap-5 xl:grid-cols-5">
        <ChartCard
          id="volume"
          className="xl:col-span-3"
          title="Scoring Volume"
          subtitle="Transactions per hour by event time, last 7 days (UTC)"
          icon={<Activity size={15} aria-hidden />}
          refreshing={refreshing}
          legend={
            <>
              <LegendItem color={SERIES[0]} label="Scored" shape="line" />
              <LegendItem color={SERIES[1]} label="Flagged" shape="line" />
            </>
          }
          chart={
            volumeRows.some((r) => r.total > 0) ? (
              <VolumeChart rows={volumeRows} />
            ) : (
              <EmptyState title="No transactions in the last 7 days" />
            )
          }
          table={
            <DataTable
              columns={['Hour (UTC)', 'Scored', 'Flagged', 'Blocked']}
              rows={volumeRows
                .filter((r) => r.total > 0)
                .slice()
                .reverse()
                .map((r) => [r.label, formatInt(r.total), formatInt(r.flagged), formatInt(r.blocked)])}
            />
          }
        />
        <GlassCard lift={false} className="xl:col-span-2">
          <CardHeader
            title="Recent High-Risk Alerts"
            subtitle="Latest flagged transactions · click to inspect"
            icon={<BellRing size={15} aria-hidden />}
          />
          <div className="mt-3 max-h-[300px] overflow-y-auto">
            <AlertFeed alerts={summary.recentAlerts} />
          </div>
        </GlassCard>
      </div>

      <EngineStrip summary={summary} />
    </motion.div>
  );
}

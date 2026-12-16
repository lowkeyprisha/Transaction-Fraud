import { AnimatePresence, MotionConfig, motion } from 'framer-motion';
import { FlaskConical, LayoutDashboard, ListFilter, ScrollText, ShieldCheck, SlidersHorizontal } from 'lucide-react';
import { useEffect, useState, type ReactNode } from 'react';
import { api } from './api/client';
import type { AnalyticsSummary, HealthStatus } from './api/types';
import { InspectorDrawer } from './components/InspectorDrawer';
import { InspectorProvider, useInspector } from './components/inspector';
import { LatencyBadge } from './components/LatencyBadge';
import { StatusDot } from './components/StatusDot';
import { usePolling } from './hooks/usePolling';
import { formatInt } from './lib/format';
import { cn } from './lib/cn';
import { AuditLedgerView } from './views/AuditLedgerView';
import { FlaggedQueueView } from './views/FlaggedQueueView';
import { OverviewView } from './views/OverviewView';
import { RuleStudioView } from './views/RuleStudioView';
import { SimulatorView } from './views/SimulatorView';

type TabId = 'overview' | 'queue' | 'simulator' | 'rules' | 'ledger';

interface TabDef {
  id: TabId;
  label: string;
  short: string;
  icon: ReactNode;
  render: () => ReactNode;
}

const TABS: TabDef[] = [
  { id: 'overview', label: 'Command Overview', short: 'Overview', icon: <LayoutDashboard size={15} aria-hidden />, render: () => <OverviewView /> },
  { id: 'queue', label: 'Flagged Queue', short: 'Queue', icon: <ListFilter size={15} aria-hidden />, render: () => <FlaggedQueueView /> },
  { id: 'simulator', label: 'Simulator & 100K Stress Test', short: 'Simulator', icon: <FlaskConical size={15} aria-hidden />, render: () => <SimulatorView /> },
  { id: 'rules', label: 'Rule Engine Studio', short: 'Rules', icon: <SlidersHorizontal size={15} aria-hidden />, render: () => <RuleStudioView /> },
  { id: 'ledger', label: 'Immutable Audit Ledger', short: 'Ledger', icon: <ScrollText size={15} aria-hidden />, render: () => <AuditLedgerView /> },
];

function readTab(): TabId {
  const hash = window.location.hash.replace('#', '') as TabId;
  return TABS.some((t) => t.id === hash) ? hash : 'overview';
}

function EngineHealth({ health, error }: { health: HealthStatus | undefined; error: unknown }) {
  const up = !error && health?.status === 'UP';
  const db = health?.components?.db?.details?.database as string | undefined;
  return (
    <div className="inline-flex items-center gap-2.5 rounded-full border border-white/[0.08] bg-white/[0.03] py-1 pl-2.5 pr-3 text-xs">
      <StatusDot tone={health === undefined && !error ? 'idle' : up ? 'good' : 'critical'} />
      <span className="text-ink">{health === undefined && !error ? 'Connecting…' : up ? 'Engine online' : 'Engine offline'}</span>
      {up && db && <span className="text-ink-muted">· {db}</span>}
    </div>
  );
}

function Header({ tab, onTab }: { tab: TabId; onTab: (t: TabId) => void }) {
  const { dataVersion } = useInspector();
  const health = usePolling((signal) => api.health(signal), 10_000);
  const summary = usePolling<AnalyticsSummary>((signal) => api.summary(signal), 8_000, [dataVersion]);
  const perf = summary.data?.performance;
  const liveP95 = perf ? (perf.liveQuerySamples > 0 ? perf.liveQueryP95Ms : perf.lastBenchmarkP95Ms) : null;

  return (
    <header className="sticky top-0 z-30 border-b border-white/[0.06] bg-canvas/75 backdrop-blur-xl">
      <div className="mx-auto flex max-w-[1600px] flex-wrap items-center justify-between gap-4 px-6 pt-4">
        <div className="flex items-center gap-3">
          <div className="relative flex h-10 w-10 items-center justify-center rounded-xl border border-cyan-400/30 bg-gradient-to-br from-cyan-400/20 to-violet-500/10 shadow-[0_0_24px_-6px_rgba(34,211,238,0.6)]">
            <ShieldCheck size={20} className="text-cyan-300" aria-hidden />
          </div>
          <div>
            <h1 className="text-[15px] font-semibold tracking-tight text-ink">Risk Operations Console</h1>
            <p className="text-[11px] text-ink-secondary">Transaction Risk Analyser · Fraud Detection Engine</p>
          </div>
        </div>
        <div className="flex flex-wrap items-center gap-2">
          {summary.data && (
            <span className="hidden items-center gap-1.5 rounded-full border border-white/[0.08] bg-white/[0.03] px-3 py-1 text-xs text-ink-secondary lg:inline-flex">
              Ledger <span className="font-mono text-ink">{formatInt(summary.data.engine.auditChainLength)}</span> entries
            </span>
          )}
          <LatencyBadge ms={liveP95} detail="p95 of recent indexed flagged-queue lookups, measured server-side" />
          <EngineHealth health={health.data} error={health.error} />
        </div>
      </div>
      <nav className="mx-auto mt-3 flex max-w-[1600px] gap-1 overflow-x-auto px-4" aria-label="Console sections">
        {TABS.map((t) => {
          const active = t.id === tab;
          return (
            <button
              key={t.id}
              type="button"
              onClick={() => onTab(t.id)}
              aria-current={active ? 'page' : undefined}
              className={cn(
                'relative flex shrink-0 items-center gap-2 px-3 pb-3 pt-2 text-sm font-medium transition-colors focus:outline-none focus-visible:text-ink',
                active ? 'text-ink' : 'text-ink-muted hover:text-ink-secondary',
              )}
            >
              <span className={active ? 'text-cyan-300' : undefined}>{t.icon}</span>
              <span className="hidden md:inline">{t.label}</span>
              <span className="md:hidden">{t.short}</span>
              {active && (
                <motion.span
                  layoutId="tab-underline"
                  className="absolute inset-x-2 -bottom-px h-[2px] rounded-full bg-gradient-to-r from-cyan-400 to-violet-400"
                  transition={{ type: 'spring', stiffness: 380, damping: 30 }}
                />
              )}
            </button>
          );
        })}
      </nav>
    </header>
  );
}

function Shell() {
  const [tab, setTab] = useState<TabId>(readTab);

  useEffect(() => {
    const onHash = () => setTab(readTab());
    window.addEventListener('hashchange', onHash);
    return () => window.removeEventListener('hashchange', onHash);
  }, []);

  const select = (t: TabId) => {
    setTab(t);
    window.history.replaceState(null, '', `#${t}`);
  };

  const current = TABS.find((t) => t.id === tab) ?? TABS[0];

  return (
    <div className="relative min-h-screen">
      <div className="canvas-backdrop pointer-events-none fixed inset-0" aria-hidden />
      <div className="canvas-grid pointer-events-none fixed inset-x-0 top-0 h-[520px]" aria-hidden />
      <div className="relative">
        <Header tab={tab} onTab={select} />
        <main className="mx-auto max-w-[1600px] px-6 pb-16 pt-6">
          <AnimatePresence mode="wait">
            <motion.div key={current.id} initial={{ opacity: 0, y: 8 }} animate={{ opacity: 1, y: 0 }} exit={{ opacity: 0, y: -6 }} transition={{ duration: 0.2 }}>
              {current.render()}
            </motion.div>
          </AnimatePresence>
        </main>
      </div>
      <InspectorDrawer />
    </div>
  );
}

export function App() {
  return (
    <MotionConfig reducedMotion="user">
      <InspectorProvider>
        <Shell />
      </InspectorProvider>
    </MotionConfig>
  );
}

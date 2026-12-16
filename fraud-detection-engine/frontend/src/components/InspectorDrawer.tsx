import { AnimatePresence, motion } from 'framer-motion';
import { ArrowDown, Clock, Cpu, Fingerprint, Globe2, MapPin, Plane, ShieldAlert, ShieldCheck, Store, User, X } from 'lucide-react';
import { useEffect, useRef, type ReactNode } from 'react';
import { api } from '../api/client';
import type { RuleResult, TransactionDetail } from '../api/types';
import { usePolling } from '../hooks/usePolling';
import { formatCoord, formatDateTime, formatInt, formatMoney, formatMs } from '../lib/format';
import { DecisionBadge } from './DecisionBadge';
import { ErrorBanner, Skeleton } from './Feedback';
import { GeoTrace } from './GeoTrace';
import { HashText } from './HashText';
import { useInspector } from './inspector';
import { RiskGauge } from './RiskGauge';
import { RuleBreakdown } from './RuleBreakdown';

function Section({ title, icon, children }: { title: string; icon: ReactNode; children: ReactNode }) {
  return (
    <section className="border-t border-white/[0.06] px-6 py-5">
      <h4 className="mb-3 flex items-center gap-2 text-[11px] font-semibold uppercase tracking-[0.12em] text-ink-secondary">
        {icon}
        {title}
      </h4>
      {children}
    </section>
  );
}

function Fact({ label, children, mono = false }: { label: string; children: ReactNode; mono?: boolean }) {
  return (
    <div className="min-w-0">
      <dt className="text-[10px] uppercase tracking-[0.1em] text-ink-muted">{label}</dt>
      <dd className={mono ? 'mt-0.5 truncate font-mono text-[13px] text-ink' : 'mt-0.5 truncate text-sm text-ink'}>{children}</dd>
    </div>
  );
}

interface GeoDetails {
  distanceKm: number;
  elapsedMinutes: number;
  speedKmh: number;
  maxSpeedKmh: number;
  fromCountry: string;
  toCountry: string;
  fromLat: number;
  fromLon: number;
  toLat: number;
  toLon: number;
}

function geoDetails(rules: RuleResult[]): { details: GeoDetails | null; impossible: boolean; triggered: boolean } {
  const geo = rules.find((r) => r.rule === 'GEO_MISMATCH');
  const d = geo?.details as Partial<GeoDetails> | undefined;
  if (!geo || !d || typeof d.fromLat !== 'number' || typeof d.fromLon !== 'number') {
    return { details: null, impossible: false, triggered: Boolean(geo?.triggered) };
  }
  const impossible = typeof d.speedKmh === 'number' && typeof d.maxSpeedKmh === 'number' && d.speedKmh > d.maxSpeedKmh;
  return { details: d as GeoDetails, impossible, triggered: geo.triggered };
}

function DrawerBody({ tx }: { tx: TransactionDetail }) {
  const geo = geoDetails(tx.rules);
  return (
    <>
      <div className="grid grid-cols-1 items-center gap-6 px-6 pb-6 pt-2 sm:grid-cols-[auto,1fr]">
        <div className="mx-auto">
          <RiskGauge score={tx.riskScore} decision={tx.decision} size={184} />
        </div>
        <div className="space-y-4">
          <div className="flex flex-wrap items-center gap-2">
            <DecisionBadge decision={tx.decision} size="md" />
            {tx.triggeredRules.length === 0 && <span className="text-xs text-ink-secondary">No rules triggered</span>}
          </div>
          <div>
            <div className="text-3xl font-semibold tracking-tight text-ink">{formatMoney(tx.amount, tx.currency)}</div>
            <div className="mt-1 text-xs text-ink-secondary">
              {tx.merchantCategory.replace(/_/g, ' ')} · {tx.merchantId}
            </div>
          </div>
          <dl className="grid grid-cols-2 gap-3">
            <Fact label="Account" mono>
              {tx.accountId}
            </Fact>
            <Fact label="Event time">{formatDateTime(tx.createdAt)}</Fact>
            <Fact label="Lookup" mono>
              {formatMs(tx.queryTimeMs)}
            </Fact>
            <Fact label="Country" mono>
              {tx.countryCode}
            </Fact>
          </dl>
        </div>
      </div>

      <Section title="Rule contributions" icon={<Cpu size={13} aria-hidden />}>
        <RuleBreakdown rules={tx.rules} compact />
      </Section>

      <Section title="Geo & device" icon={<Globe2 size={13} aria-hidden />}>
        {geo.details && geo.impossible && (
          <motion.div
            initial={{ opacity: 0, y: 6 }}
            animate={{ opacity: 1, y: 0 }}
            className="mb-3 flex gap-3 rounded-xl border border-rose-500/30 bg-rose-500/[0.07] p-3.5"
          >
            <Plane size={18} className="mt-0.5 shrink-0 text-rose-400" aria-hidden />
            <div className="text-sm">
              <p className="font-semibold text-ink">Impossible travel detected</p>
              <p className="mt-1 text-xs leading-relaxed text-ink-secondary">
                {formatInt(geo.details.distanceKm)} km from {geo.details.fromCountry} to {geo.details.toCountry} in{' '}
                {geo.details.elapsedMinutes.toFixed(0)} min - implied{' '}
                <span className="font-mono text-ink">{formatInt(geo.details.speedKmh)} km/h</span> against a{' '}
                <span className="font-mono text-ink">{formatInt(geo.details.maxSpeedKmh)} km/h</span> ceiling.
              </p>
            </div>
          </motion.div>
        )}
        <GeoTrace
          to={{ lat: tx.latitude, lon: tx.longitude, label: tx.countryCode }}
          from={geo.details ? { lat: geo.details.fromLat, lon: geo.details.fromLon, label: geo.details.fromCountry } : null}
          pathColor={geo.impossible ? '#DC3C3D' : '#9AA4B5'}
        />
        <dl className="mt-3 grid grid-cols-2 gap-3">
          <Fact label="Coordinates" mono>
            <span className="inline-flex items-center gap-1">
              <MapPin size={12} className="text-cyan-400" aria-hidden />
              {formatCoord(tx.latitude, 'N', 'S')}, {formatCoord(tx.longitude, 'E', 'W')}
            </span>
          </Fact>
          {geo.details ? (
            <Fact label="Previous location" mono>
              {formatCoord(geo.details.fromLat, 'N', 'S')}, {formatCoord(geo.details.fromLon, 'E', 'W')}
            </Fact>
          ) : (
            <Fact label="Previous location">No prior location in window</Fact>
          )}
          <Fact label="IP address" mono>
            {tx.ipAddress ?? '-'}
          </Fact>
          <Fact label="Device" mono>
            {tx.deviceId ?? '-'}
          </Fact>
        </dl>
      </Section>

      <Section title="Audit ledger" icon={<Fingerprint size={13} aria-hidden />}>
        {tx.audit ? (
          <div className="space-y-3">
            <motion.div
              initial={{ opacity: 0, scale: 0.98 }}
              animate={{ opacity: 1, scale: 1 }}
              transition={{ delay: 0.2 }}
              className={
                tx.auditVerified
                  ? 'flex items-center gap-3 rounded-xl border border-emerald-500/30 bg-emerald-500/[0.07] p-3'
                  : 'flex items-center gap-3 rounded-xl border border-rose-500/30 bg-rose-500/[0.08] p-3'
              }
            >
              {tx.auditVerified ? (
                <ShieldCheck size={20} className="shrink-0 text-emerald-400" aria-hidden />
              ) : (
                <ShieldAlert size={20} className="shrink-0 text-rose-400" aria-hidden />
              )}
              <div className="text-xs leading-relaxed">
                <p className="font-semibold text-ink">{tx.auditVerified ? 'Entry verified' : 'Hash mismatch - entry tampered'}</p>
                <p className="text-ink-secondary">
                  SHA-256(payload ‖ prevHash) recomputed server-side {tx.auditVerified ? 'and matched' : 'and did NOT match'} the stored hash.
                </p>
              </div>
            </motion.div>
            <div className="rounded-xl border border-white/[0.06] bg-white/[0.02] p-3.5">
              <div className="mb-2 flex items-center justify-between text-[11px] text-ink-secondary">
                <span>
                  Sequence <span className="font-mono text-ink">#{formatInt(tx.audit.sequenceNum)}</span>
                </span>
                <span className="inline-flex items-center gap-1">
                  <Clock size={11} aria-hidden /> {formatDateTime(tx.audit.loggedAt)}
                </span>
              </div>
              <div className="space-y-1.5">
                <div className="flex items-center justify-between gap-2">
                  <span className="text-[10px] uppercase tracking-[0.1em] text-ink-muted">prev_hash</span>
                  <HashText value={tx.audit.prevHash} head={14} tail={10} label="previous hash" />
                </div>
                <div className="flex justify-center text-ink-muted">
                  <ArrowDown size={14} aria-hidden />
                </div>
                <div className="flex items-center justify-between gap-2">
                  <span className="text-[10px] uppercase tracking-[0.1em] text-ink-muted">current_hash</span>
                  <HashText value={tx.audit.currentHash} head={14} tail={10} label="current hash" />
                </div>
              </div>
            </div>
          </div>
        ) : (
          <p className="text-sm text-ink-secondary">No audit entry found for this transaction.</p>
        )}
      </Section>
    </>
  );
}

function DrawerSkeleton() {
  return (
    <div className="space-y-4 px-6 py-4">
      <div className="flex items-center gap-6">
        <Skeleton className="h-44 w-44 rounded-full" />
        <div className="flex-1 space-y-3">
          <Skeleton className="h-6 w-24" />
          <Skeleton className="h-9 w-40" />
          <Skeleton className="h-4 w-56" />
        </div>
      </div>
      {Array.from({ length: 5 }, (_, i) => (
        <Skeleton key={i} className="h-20 w-full" />
      ))}
    </div>
  );
}

export function InspectorDrawer() {
  const { transactionId, close } = useInspector();
  const closeRef = useRef<HTMLButtonElement>(null);
  const { data, error, loading, refresh } = usePolling<TransactionDetail | null>(
    (signal) => (transactionId ? api.transaction(transactionId, signal) : Promise.resolve(null)),
    0,
    [transactionId],
  );

  useEffect(() => {
    if (!transactionId) return;
    const onKey = (e: KeyboardEvent) => {
      if (e.key === 'Escape') close();
    };
    window.addEventListener('keydown', onKey);
    const t = window.setTimeout(() => closeRef.current?.focus(), 50);
    return () => {
      window.removeEventListener('keydown', onKey);
      window.clearTimeout(t);
    };
  }, [transactionId, close]);

  const tx = data && data.id === transactionId ? data : null;

  return (
    <AnimatePresence>
      {transactionId && (
        <>
          <motion.div
            key="backdrop"
            className="fixed inset-0 z-40 bg-[#03060C]/60 backdrop-blur-[2px]"
            initial={{ opacity: 0 }}
            animate={{ opacity: 1 }}
            exit={{ opacity: 0 }}
            onClick={close}
            aria-hidden
          />
          <motion.aside
            key="drawer"
            role="dialog"
            aria-modal="true"
            aria-label="Transaction inspector"
            className="fixed inset-y-0 right-0 z-50 flex w-full max-w-[580px] flex-col border-l border-white/[0.08] bg-[#0D1422]/95 shadow-drawer backdrop-blur-2xl"
            initial={{ x: '100%' }}
            animate={{ x: 0 }}
            exit={{ x: '100%' }}
            transition={{ type: 'spring', stiffness: 300, damping: 32 }}
          >
            <header className="flex items-center justify-between gap-3 px-6 pb-3 pt-5">
              <div className="min-w-0">
                <p className="text-[11px] font-semibold uppercase tracking-[0.14em] text-cyan-300/80">Transaction Inspector</p>
                <div className="mt-1 flex items-center gap-2 text-ink-secondary">
                  <span className="text-xs">ID</span>
                  <HashText value={transactionId} head={13} tail={0} label="transaction id" />
                </div>
              </div>
              <div className="flex items-center gap-1">
                {tx && (
                  <span className="mr-2 hidden items-center gap-1 text-[11px] text-ink-muted sm:inline-flex">
                    <User size={11} aria-hidden /> {tx.accountId}
                    <Store size={11} className="ml-2" aria-hidden /> {tx.merchantId}
                  </span>
                )}
                <button
                  ref={closeRef}
                  type="button"
                  onClick={close}
                  className="rounded-lg p-2 text-ink-secondary transition-colors hover:bg-white/[0.06] hover:text-ink focus:outline-none focus-visible:ring-2 focus-visible:ring-cyan-400/60"
                  aria-label="Close inspector"
                >
                  <X size={18} aria-hidden />
                </button>
              </div>
            </header>
            <div className="min-h-0 flex-1 overflow-y-auto pb-8">
              {error ? (
                <div className="px-6 py-4">
                  <ErrorBanner error={error} onRetry={refresh} />
                </div>
              ) : loading || !tx ? (
                <DrawerSkeleton />
              ) : (
                <DrawerBody tx={tx} />
              )}
            </div>
          </motion.aside>
        </>
      )}
    </AnimatePresence>
  );
}

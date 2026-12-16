import { AnimatePresence, motion } from 'framer-motion';
import { Check, RotateCcw, Save, Sigma, SlidersHorizontal } from 'lucide-react';
import { useEffect, useMemo, useState } from 'react';
import { api, errorMessage } from '../api/client';
import type { RuleView, ThresholdValue } from '../api/types';
import { Button, Field, Slider, TextInput, Toggle } from '../components/controls';
import { DecisionIcon } from '../components/DecisionBadge';
import { ErrorBanner, Skeleton } from '../components/Feedback';
import { GlassCard } from '../components/GlassCard';
import { useInspector } from '../components/inspector';
import { usePolling } from '../hooks/usePolling';
import { useNow } from '../hooks/useNow';
import { DECISION_BANDS, DECISION_COLORS, DECISION_LABELS, RULE_ORDER, type Accent } from '../lib/domain';
import { humanizeKey, timeAgo } from '../lib/format';
import { staggerContainer } from '../lib/motion';

const ACCENTS: Accent[] = ['cyan', 'amber', 'violet', 'rose', 'emerald'];

const THRESHOLD_HINTS: Record<string, Record<string, string>> = {
  VELOCITY: { maxTransactions: 'Max transactions allowed inside the window', windowSeconds: 'Sliding window, seconds (1-1800)' },
  AMOUNT_ANOMALY: {
    multiplier: 'Flag when amount ≥ K × rolling mean',
    zScoreThreshold: 'Soft signal above this z-score (σ)',
    hardLimit: 'Absolute high-value limit',
    minHistory: 'Prior transactions needed for a baseline',
  },
  DUPLICATE: { windowSeconds: 'Identical account + merchant + amount within, seconds' },
  GEO_MISMATCH: {
    maxSpeedKmh: 'Implied travel speed ceiling, km/h',
    minDistanceKm: 'Ignore hops shorter than this, km',
    countryChangeWindowMinutes: 'Soft signal for a country change within, minutes',
  },
  HIGH_RISK_CONTEXT: {
    highRiskCategories: 'Comma-separated merchant categories',
    nightStartHour: 'Local night starts (hour, 0-23)',
    nightEndHour: 'Local night ends (hour, 0-23)',
    nightAmountThreshold: 'Night-time amount threshold',
  },
};

const THRESHOLD_ORDER: Record<string, string[]> = {
  VELOCITY: ['maxTransactions', 'windowSeconds'],
  AMOUNT_ANOMALY: ['multiplier', 'zScoreThreshold', 'hardLimit', 'minHistory'],
  DUPLICATE: ['windowSeconds'],
  GEO_MISMATCH: ['maxSpeedKmh', 'minDistanceKm', 'countryChangeWindowMinutes'],
  HIGH_RISK_CONTEXT: ['highRiskCategories', 'nightStartHour', 'nightEndHour', 'nightAmountThreshold'],
};

function orderedKeys(ruleName: string, keys: string[]): string[] {
  const order = THRESHOLD_ORDER[ruleName] ?? [];
  const rank = (k: string) => (order.indexOf(k) === -1 ? order.length : order.indexOf(k));
  return [...keys].sort((a, b) => rank(a) - rank(b) || a.localeCompare(b));
}

type Draft = { enabled: boolean; weight: number; thresholds: Record<string, string> };

function toDraft(rule: RuleView): Draft {
  return {
    enabled: rule.enabled,
    weight: rule.weight,
    thresholds: Object.fromEntries(Object.entries(rule.thresholds).map(([k, v]) => [k, String(v)])),
  };
}

function parseThresholds(draft: Draft, original: Record<string, ThresholdValue>): { values?: Record<string, ThresholdValue>; error?: string } {
  const out: Record<string, ThresholdValue> = {};
  for (const [key, raw] of Object.entries(draft.thresholds)) {
    const kind = typeof original[key];
    if (kind === 'number') {
      const n = Number(raw);
      if (raw.trim() === '' || !Number.isFinite(n)) return { error: `${humanizeKey(key)} must be a number` };
      out[key] = n;
    } else if (kind === 'boolean') {
      out[key] = raw === 'true';
    } else {
      out[key] = raw.trim();
    }
  }
  return { values: out };
}

function RuleCard({ rule, accent, onSaved }: { rule: RuleView; accent: Accent; onSaved: (rule: RuleView) => void }) {
  const [draft, setDraft] = useState<Draft>(() => toDraft(rule));
  const [saving, setSaving] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [savedAt, setSavedAt] = useState<number | null>(null);
  const now = useNow(30_000);

  useEffect(() => setDraft(toDraft(rule)), [rule]);

  const dirty = useMemo(() => JSON.stringify(draft) !== JSON.stringify(toDraft(rule)), [draft, rule]);
  const isDefault = useMemo(
    () => draft.weight === rule.defaultWeight && Object.entries(rule.defaultThresholds).every(([k, v]) => draft.thresholds[k] === String(v)),
    [draft, rule],
  );

  const persist = async (payload: Draft) => {
    const parsed = parseThresholds(payload, rule.thresholds);
    if (parsed.error) {
      setError(parsed.error);
      return;
    }
    setSaving(true);
    setError(null);
    try {
      const updated = await api.updateRule(rule.ruleName, { enabled: payload.enabled, weight: payload.weight, thresholds: parsed.values });
      onSaved(updated);
      setSavedAt(Date.now());
    } catch (e) {
      setError(errorMessage(e));
    } finally {
      setSaving(false);
    }
  };

  const toggle = (enabled: boolean) => {
    const next = { ...toDraft(rule), enabled };
    setDraft((d) => ({ ...d, enabled }));
    void persist(next);
  };

  const hints = THRESHOLD_HINTS[rule.ruleName] ?? {};

  return (
    <GlassCard accent={accent} className="flex flex-col p-5">
      <div className="flex items-start justify-between gap-4">
        <div className="min-w-0">
          <h3 className="text-base font-semibold tracking-tight text-ink">{rule.displayName}</h3>
          <p className="mt-0.5 font-mono text-[11px] text-ink-muted">{rule.ruleName}</p>
        </div>
        <div className="flex items-center gap-2">
          <span className="text-[11px] text-ink-secondary">{draft.enabled ? 'Enabled' : 'Disabled'}</span>
          <Toggle checked={draft.enabled} onChange={toggle} label={`Enable ${rule.displayName}`} disabled={saving} />
        </div>
      </div>
      <p className="mt-3 text-xs leading-relaxed text-ink-secondary">{rule.description}</p>

      <div className={draft.enabled ? 'mt-5 space-y-5' : 'mt-5 space-y-5 opacity-50'}>
        <div>
          <div className="mb-2 flex items-center justify-between">
            <span className="text-[11px] font-medium uppercase tracking-[0.08em] text-ink-secondary">Weight</span>
            <span className="font-mono text-sm tabular-nums text-ink">
              {draft.weight}
              <span className="text-ink-muted"> / 100 pts at full severity</span>
            </span>
          </div>
          <Slider label={`${rule.displayName} weight`} value={draft.weight} min={0} max={100} onChange={(weight) => setDraft((d) => ({ ...d, weight }))} />
          <div className="mt-1 flex justify-between text-[10px] text-ink-muted">
            <span>0</span>
            <span>default {rule.defaultWeight}</span>
            <span>100</span>
          </div>
        </div>
        <div className="grid grid-cols-1 gap-3 sm:grid-cols-2">
          {orderedKeys(rule.ruleName, Object.keys(draft.thresholds)).map((key) => (
            <Field key={key} label={humanizeKey(key)} hint={hints[key]} className={key === 'highRiskCategories' ? 'sm:col-span-2' : undefined}>
              {(id) => (
                <TextInput
                  id={id}
                  value={draft.thresholds[key]}
                  inputMode={typeof rule.thresholds[key] === 'number' ? 'decimal' : 'text'}
                  onChange={(e) => setDraft((d) => ({ ...d, thresholds: { ...d.thresholds, [key]: e.target.value } }))}
                  className="font-mono"
                />
              )}
            </Field>
          ))}
        </div>
      </div>

      {error && <ErrorBanner error={error} className="mt-4" />}

      <div className="mt-5 flex items-center justify-between gap-3 border-t border-white/[0.06] pt-4">
        <span className="text-[11px] text-ink-muted">
          v{rule.version} · updated {timeAgo(rule.updatedAt, now)}
        </span>
        <div className="flex items-center gap-2">
          <AnimatePresence>
            {savedAt && !dirty && (
              <motion.span
                key={savedAt}
                initial={{ opacity: 0, scale: 0.9 }}
                animate={{ opacity: 1, scale: 1 }}
                exit={{ opacity: 0 }}
                className="inline-flex items-center gap-1 text-[11px] text-emerald-300"
              >
                <Check size={12} aria-hidden /> Persisted to MySQL
              </motion.span>
            )}
          </AnimatePresence>
          <Button
            size="sm"
            variant="ghost"
            disabled={isDefault || saving}
            icon={<RotateCcw size={13} aria-hidden />}
            onClick={() =>
              setDraft((d) => ({
                ...d,
                weight: rule.defaultWeight,
                thresholds: Object.fromEntries(Object.entries(rule.defaultThresholds).map(([k, v]) => [k, String(v)])),
              }))
            }
          >
            Defaults
          </Button>
          <Button size="sm" variant="primary" disabled={!dirty} loading={saving} icon={<Save size={13} aria-hidden />} onClick={() => persist(draft)}>
            Save
          </Button>
        </div>
      </div>
    </GlassCard>
  );
}

function ScoringModel({ rules }: { rules: RuleView[] }) {
  const maxScore = rules.filter((r) => r.enabled).reduce((s, r) => s + r.weight, 0);
  return (
    <GlassCard lift={false} className="p-5">
      <div className="flex flex-wrap items-start justify-between gap-5">
        <div className="max-w-xl">
          <h3 className="flex items-center gap-2 text-sm font-semibold text-ink">
            <Sigma size={15} className="text-ink-secondary" aria-hidden /> Scoring model
          </h3>
          <p className="mt-2 text-xs leading-relaxed text-ink-secondary">
            Each enabled rule returns a severity between 0 and 1. Its contribution is{' '}
            <span className="font-mono text-ink">round(weight × severity)</span>, and the risk score is the sum of contributions clamped to{' '}
            <span className="font-mono text-ink">0-100</span>. Changes are written to <span className="font-mono text-ink">rule_configs</span> and take effect on the next transaction.
          </p>
          <p className="mt-2 text-xs text-ink-secondary">
            Maximum reachable score with the current weights: <span className="font-mono text-ink">{Math.min(100, maxScore)}</span>
            {maxScore > 100 && <span className="text-ink-muted"> (sum {maxScore}, clamped)</span>}
          </p>
        </div>
        <div className="w-full max-w-md">
          <div className="flex h-3 gap-[2px] overflow-hidden rounded-full" aria-hidden>
            {DECISION_BANDS.map((b) => (
              <div key={b.decision} style={{ flex: b.to - b.from + 1, backgroundColor: DECISION_COLORS[b.decision] }} />
            ))}
          </div>
          <div className="mt-2 flex">
            {DECISION_BANDS.map((b) => (
              <div key={b.decision} style={{ flex: b.to - b.from + 1 }} className="text-[11px] text-ink-secondary">
                <span className="flex items-center gap-1 text-ink">
                  <DecisionIcon decision={b.decision} size={12} /> {DECISION_LABELS[b.decision]}
                </span>
                <span className="font-mono">
                  {b.from}-{b.to}
                </span>
              </div>
            ))}
          </div>
        </div>
      </div>
    </GlassCard>
  );
}

export function RuleStudioView() {
  const { notifyDataChanged } = useInspector();
  const { data, error, loading, refresh } = usePolling((signal) => api.rules(signal), 0);
  const [rules, setRules] = useState<RuleView[] | null>(null);

  useEffect(() => {
    if (!data) return;
    const order = new Map<string, number>(RULE_ORDER.map((r, i) => [r, i]));
    setRules([...data].sort((a, b) => (order.get(a.ruleName) ?? 99) - (order.get(b.ruleName) ?? 99)));
  }, [data]);

  const onSaved = (updated: RuleView) => {
    setRules((current) => current?.map((r) => (r.ruleName === updated.ruleName ? updated : r)) ?? null);
    notifyDataChanged();
  };

  if (loading && !rules) {
    return (
      <div className="grid grid-cols-1 gap-5 lg:grid-cols-2 2xl:grid-cols-3">
        {Array.from({ length: 5 }, (_, i) => (
          <Skeleton key={i} className="h-[380px] rounded-2xl" />
        ))}
      </div>
    );
  }
  if (!rules) return <ErrorBanner error={error ?? 'Rules unavailable'} onRetry={refresh} />;

  return (
    <motion.div className="space-y-5" initial="hidden" animate="show" variants={staggerContainer}>
      <ScoringModel rules={rules} />
      <div className="grid grid-cols-1 gap-5 lg:grid-cols-2 2xl:grid-cols-3">
        {rules.map((rule, i) => (
          <RuleCard key={rule.ruleName} rule={rule} accent={ACCENTS[i % ACCENTS.length]} onSaved={onSaved} />
        ))}
        <GlassCard lift={false} className="flex flex-col justify-center gap-2 border-dashed p-5 text-xs text-ink-secondary">
          <p className="flex items-center gap-2 text-sm font-semibold text-ink">
            <SlidersHorizontal size={15} className="text-ink-secondary" aria-hidden /> Tuning tips
          </p>
          <p>Use the Simulator presets after a change to see the new contribution of each rule on the same attack pattern.</p>
          <p>Disabling a rule removes its contribution immediately; existing decisions and their audit entries stay unchanged.</p>
          <p>Optimistic locking on rule_configs rejects concurrent edits with HTTP 409 instead of silently overwriting them.</p>
        </GlassCard>
      </div>
    </motion.div>
  );
}

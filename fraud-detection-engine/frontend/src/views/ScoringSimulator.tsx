import { AnimatePresence, motion } from 'framer-motion';
import { Copy as CopyIcon, FlaskConical, Maximize2, Plane, Send, ShoppingBag, TrendingUp, Zap } from 'lucide-react';
import { useEffect, useState, type FormEvent, type ReactNode } from 'react';
import { api, errorMessage } from '../api/client';
import type { RuleView, ScoreRequest, ScoreResponse } from '../api/types';
import { Button, Field, SelectInput, TextInput } from '../components/controls';
import { DecisionBadge } from '../components/DecisionBadge';
import { ErrorBanner } from '../components/Feedback';
import { CardHeader, GlassCard } from '../components/GlassCard';
import { HashText } from '../components/HashText';
import { useInspector } from '../components/inspector';
import { RiskGauge } from '../components/RiskGauge';
import { RuleBreakdown } from '../components/RuleBreakdown';
import { formatInt, formatMoney, formatMs } from '../lib/format';
import { MERCHANT_CATEGORIES, SCENARIOS, type ScenarioId } from '../lib/scenarios';
import { cn } from '../lib/cn';

const SCENARIO_ICONS: Record<ScenarioId, ReactNode> = {
  normal: <ShoppingBag size={15} aria-hidden />,
  velocity: <Zap size={15} aria-hidden />,
  travel: <Plane size={15} aria-hidden />,
  spike: <TrendingUp size={15} aria-hidden />,
  duplicate: <CopyIcon size={15} aria-hidden />,
};

interface FormState {
  accountId: string;
  merchantId: string;
  merchantCategory: string;
  amount: string;
  currency: string;
  latitude: string;
  longitude: string;
  countryCode: string;
  ipAddress: string;
  deviceId: string;
}

const DEFAULT_FORM: FormState = {
  accountId: 'ACC-DEMO-0001',
  merchantId: 'M-00042',
  merchantCategory: 'GROCERY',
  amount: '84.20',
  currency: 'USD',
  latitude: '40.7128',
  longitude: '-74.0060',
  countryCode: 'US',
  ipAddress: '203.0.113.10',
  deviceId: 'dev-7f3a',
};

function toForm(req: ScoreRequest): FormState {
  return {
    accountId: req.accountId,
    merchantId: req.merchantId,
    merchantCategory: req.merchantCategory,
    amount: req.amount.toFixed(2),
    currency: req.currency,
    latitude: String(req.latitude),
    longitude: String(req.longitude),
    countryCode: req.countryCode,
    ipAddress: req.ipAddress ?? '',
    deviceId: req.deviceId ?? '',
  };
}

function validate(form: FormState): { request?: ScoreRequest; errors: Partial<Record<keyof FormState, string>> } {
  const errors: Partial<Record<keyof FormState, string>> = {};
  const amount = Number(form.amount);
  const latitude = Number(form.latitude);
  const longitude = Number(form.longitude);
  if (!/^[A-Za-z0-9_-]{1,32}$/.test(form.accountId)) errors.accountId = 'Letters, digits, - or _ (max 32)';
  if (!/^[A-Za-z0-9_-]{1,32}$/.test(form.merchantId)) errors.merchantId = 'Letters, digits, - or _ (max 32)';
  if (!Number.isFinite(amount) || amount < 0.01) errors.amount = 'Amount must be at least 0.01';
  if (!/^[A-Za-z]{3}$/.test(form.currency)) errors.currency = '3-letter ISO code';
  if (!Number.isFinite(latitude) || latitude < -90 || latitude > 90) errors.latitude = '-90 to 90';
  if (!Number.isFinite(longitude) || longitude < -180 || longitude > 180) errors.longitude = '-180 to 180';
  if (!/^[A-Za-z]{2}$/.test(form.countryCode)) errors.countryCode = '2-letter ISO code';
  if (Object.keys(errors).length > 0) return { errors };
  return {
    errors,
    request: {
      accountId: form.accountId.trim(),
      merchantId: form.merchantId.trim(),
      merchantCategory: form.merchantCategory,
      amount,
      currency: form.currency.toUpperCase(),
      latitude,
      longitude,
      countryCode: form.countryCode.toUpperCase(),
      ipAddress: form.ipAddress.trim() || undefined,
      deviceId: form.deviceId.trim() || undefined,
    },
  };
}

interface Progress {
  label: string;
  done: number;
  total: number;
}

export function ScoringSimulator() {
  const { open, notifyDataChanged } = useInspector();
  const [form, setForm] = useState<FormState>(DEFAULT_FORM);
  const [scenario, setScenario] = useState<ScenarioId | null>(null);
  const [errors, setErrors] = useState<Partial<Record<keyof FormState, string>>>({});
  const [busy, setBusy] = useState(false);
  const [progress, setProgress] = useState<Progress | null>(null);
  const [result, setResult] = useState<ScoreResponse | null>(null);
  const [error, setError] = useState<unknown>(null);
  const [weights, setWeights] = useState<Record<string, number>>({});

  useEffect(() => {
    const controller = new AbortController();
    api
      .rules(controller.signal)
      .then((rules: RuleView[]) => setWeights(Object.fromEntries(rules.map((r) => [r.ruleName, r.weight]))))
      .catch(() => undefined);
    return () => controller.abort();
  }, [result]);

  const set = (key: keyof FormState) => (value: string) => {
    setForm((f) => ({ ...f, [key]: value }));
    setErrors((e) => ({ ...e, [key]: undefined }));
  };

  const run = async (scenarioId: ScenarioId | null, formOverride?: FormState) => {
    setBusy(true);
    setError(null);
    try {
      const now = Date.now();
      if (scenarioId) {
        const plan = SCENARIOS.find((s) => s.id === scenarioId)!.build(now);
        setForm(toForm(plan.final));
        for (let i = 0; i < plan.warmups.length; i++) {
          setProgress({ label: 'Replaying account history', done: i + 1, total: plan.warmups.length + 1 });
          await api.score(plan.warmups[i]);
        }
        setProgress({ label: 'Scoring final transaction', done: plan.warmups.length + 1, total: plan.warmups.length + 1 });
        setResult(await api.score(plan.final));
      } else {
        const { request, errors: validation } = validate(formOverride ?? form);
        setErrors(validation);
        if (!request) return;
        setProgress({ label: 'Scoring transaction', done: 1, total: 1 });
        setResult(await api.score(request));
      }
      notifyDataChanged();
    } catch (e) {
      setError(e);
    } finally {
      setBusy(false);
      setProgress(null);
    }
  };

  const onSubmit = (e: FormEvent) => {
    e.preventDefault();
    setScenario(null);
    void run(null);
  };

  const pick = (id: ScenarioId) => {
    setScenario(id);
    void run(id);
  };

  return (
    <GlassCard lift={false} className="flex h-full flex-col">
      <CardHeader
        title="Single Transaction Simulator"
        subtitle="Score through the live rule engine; every result is persisted and hash-chained"
        icon={<FlaskConical size={15} aria-hidden />}
      />

      <div className="px-5 pt-4">
        <p className="mb-2 text-[11px] font-medium uppercase tracking-[0.08em] text-ink-secondary">Attack presets</p>
        <div className="grid grid-cols-2 gap-2 md:grid-cols-3">
          {SCENARIOS.map((s) => (
            <motion.button
              key={s.id}
              type="button"
              whileHover={{ y: -2 }}
              whileTap={{ scale: 0.98 }}
              transition={{ type: 'spring', stiffness: 300, damping: 24 }}
              disabled={busy}
              onClick={() => pick(s.id)}
              className={cn(
                'flex flex-col items-start gap-1 rounded-xl border px-3 py-2.5 text-left transition-colors disabled:opacity-60',
                scenario === s.id ? 'border-cyan-400/50 bg-cyan-400/[0.08]' : 'border-white/[0.08] bg-white/[0.02] hover:bg-white/[0.05]',
              )}
            >
              <span className="flex items-center gap-1.5 text-xs font-semibold text-ink">
                <span className={scenario === s.id ? 'text-cyan-300' : 'text-ink-secondary'}>{SCENARIO_ICONS[s.id]}</span>
                {s.name}
              </span>
              <span className="text-[11px] leading-snug text-ink-secondary">{s.tagline}</span>
              <span className="text-[10px] uppercase tracking-wider text-ink-muted">{s.expectation}</span>
            </motion.button>
          ))}
        </div>
      </div>

      <form onSubmit={onSubmit} className="grid grid-cols-2 gap-3 px-5 pt-5 md:grid-cols-4" noValidate>
        <Field label="Account ID" error={errors.accountId} className="col-span-2">
          {(id) => <TextInput id={id} value={form.accountId} onChange={(e) => set('accountId')(e.target.value)} className="font-mono" />}
        </Field>
        <Field label="Merchant ID" error={errors.merchantId}>
          {(id) => <TextInput id={id} value={form.merchantId} onChange={(e) => set('merchantId')(e.target.value)} className="font-mono" />}
        </Field>
        <Field label="Category">
          {(id) => (
            <SelectInput id={id} value={form.merchantCategory} onChange={(e) => set('merchantCategory')(e.target.value)}>
              {MERCHANT_CATEGORIES.map((c) => (
                <option key={c} value={c}>
                  {c.replace(/_/g, ' ')}
                </option>
              ))}
            </SelectInput>
          )}
        </Field>
        <Field label="Amount" error={errors.amount}>
          {(id) => <TextInput id={id} inputMode="decimal" value={form.amount} onChange={(e) => set('amount')(e.target.value)} className="font-mono" />}
        </Field>
        <Field label="Currency" error={errors.currency}>
          {(id) => <TextInput id={id} maxLength={3} value={form.currency} onChange={(e) => set('currency')(e.target.value.toUpperCase())} className="font-mono" />}
        </Field>
        <Field label="Country" error={errors.countryCode}>
          {(id) => <TextInput id={id} maxLength={2} value={form.countryCode} onChange={(e) => set('countryCode')(e.target.value.toUpperCase())} className="font-mono" />}
        </Field>
        <Field label="Device ID">
          {(id) => <TextInput id={id} value={form.deviceId} onChange={(e) => set('deviceId')(e.target.value)} className="font-mono" />}
        </Field>
        <Field label="Latitude" error={errors.latitude}>
          {(id) => <TextInput id={id} inputMode="decimal" value={form.latitude} onChange={(e) => set('latitude')(e.target.value)} className="font-mono" />}
        </Field>
        <Field label="Longitude" error={errors.longitude}>
          {(id) => <TextInput id={id} inputMode="decimal" value={form.longitude} onChange={(e) => set('longitude')(e.target.value)} className="font-mono" />}
        </Field>
        <Field label="IP address" className="col-span-2">
          {(id) => <TextInput id={id} value={form.ipAddress} onChange={(e) => set('ipAddress')(e.target.value)} className="font-mono" />}
        </Field>
        <div className="col-span-2 flex items-center gap-3 md:col-span-4">
          <Button type="submit" variant="primary" loading={busy && !scenario} disabled={busy} icon={<Send size={15} aria-hidden />}>
            Score Transaction
          </Button>
          <AnimatePresence>
            {progress && (
              <motion.div initial={{ opacity: 0, x: -6 }} animate={{ opacity: 1, x: 0 }} exit={{ opacity: 0 }} className="flex min-w-0 flex-1 items-center gap-3 text-xs text-ink-secondary">
                <span className="truncate">
                  {progress.label} · {progress.done}/{progress.total}
                </span>
                <span className="h-1 flex-1 overflow-hidden rounded-full bg-white/[0.06]">
                  <motion.span className="block h-full rounded-full bg-cyan-400" animate={{ width: `${(progress.done / progress.total) * 100}%` }} />
                </span>
              </motion.div>
            )}
          </AnimatePresence>
        </div>
      </form>

      <div className="px-5 pt-4">
        <ErrorBanner error={error ? errorMessage(error) : null} />
      </div>

      <div className="flex-1 px-5 pb-5 pt-4">
        <AnimatePresence mode="wait">
          {result ? (
            <motion.div
              key={result.transactionId}
              initial={{ opacity: 0, y: 12 }}
              animate={{ opacity: 1, y: 0 }}
              exit={{ opacity: 0, y: -8 }}
              transition={{ type: 'spring', stiffness: 260, damping: 26 }}
              className="rounded-2xl border border-white/[0.08] bg-white/[0.02] p-4"
            >
              <div className="flex flex-col items-center gap-5 sm:flex-row sm:items-start">
                <RiskGauge score={result.riskScore} decision={result.decision} size={176} />
                <div className="w-full min-w-0 flex-1 space-y-3">
                  <div className="flex flex-wrap items-center justify-between gap-2">
                    <DecisionBadge decision={result.decision} size="md" />
                    <Button size="sm" variant="ghost" icon={<Maximize2 size={13} aria-hidden />} onClick={() => open(result.transactionId)}>
                      Open in Inspector
                    </Button>
                  </div>
                  <div className="text-2xl font-semibold tracking-tight text-ink">{formatMoney(result.amount, result.currency)}</div>
                  <dl className="grid grid-cols-2 gap-x-4 gap-y-2 text-xs">
                    <div>
                      <dt className="text-ink-muted">Transaction</dt>
                      <dd className="font-mono text-ink">{result.transactionId}</dd>
                    </div>
                    <div>
                      <dt className="text-ink-muted">Engine time</dt>
                      <dd className="font-mono text-ink">{formatMs(result.processingTimeMs)}</dd>
                    </div>
                    <div>
                      <dt className="text-ink-muted">Audit sequence</dt>
                      <dd className="font-mono text-ink">#{formatInt(result.audit.sequenceNum)}</dd>
                    </div>
                    <div>
                      <dt className="text-ink-muted">Current hash</dt>
                      <dd>
                        <HashText value={result.audit.currentHash} label="current hash" />
                      </dd>
                    </div>
                  </dl>
                </div>
              </div>
              <div className="mt-4">
                <RuleBreakdown rules={result.rules} weights={weights} compact />
              </div>
            </motion.div>
          ) : (
            <motion.div key="empty" initial={{ opacity: 0 }} animate={{ opacity: 1 }} className="flex h-full min-h-[200px] items-center justify-center rounded-2xl border border-dashed border-white/[0.08] p-6 text-center text-sm text-ink-secondary">
              Pick an attack preset or submit the form to see the per-rule breakdown, risk gauge and audit hash.
            </motion.div>
          )}
        </AnimatePresence>
      </div>
    </GlassCard>
  );
}

import type { Decision } from '../api/types';

export const RULE_LABELS: Record<string, string> = {
  VELOCITY: 'Velocity Burst',
  AMOUNT_ANOMALY: 'Amount Anomaly',
  DUPLICATE: 'Duplicate',
  GEO_MISMATCH: 'Impossible Travel',
  HIGH_RISK_CONTEXT: 'High-Risk Context',
};

export const RULE_ORDER = ['VELOCITY', 'AMOUNT_ANOMALY', 'DUPLICATE', 'GEO_MISMATCH', 'HIGH_RISK_CONTEXT'] as const;

export function ruleLabel(rule: string): string {
  return RULE_LABELS[rule] ?? rule;
}

/** Status palette (reserved for decisions). Always paired with an icon and a text label. */
export const DECISION_COLORS: Record<Decision, string> = {
  APPROVE: '#0AAC23',
  REVIEW: '#FBB315',
  BLOCK: '#DC3C3D',
};

export const DECISION_LABELS: Record<Decision, string> = {
  APPROVE: 'Approve',
  REVIEW: 'Review',
  BLOCK: 'Block',
};

export const DECISION_BANDS: { decision: Decision; from: number; to: number }[] = [
  { decision: 'APPROVE', from: 0, to: 39 },
  { decision: 'REVIEW', from: 40, to: 69 },
  { decision: 'BLOCK', from: 70, to: 100 },
];

export function decisionForScore(score: number): Decision {
  if (score >= 70) return 'BLOCK';
  if (score >= 40) return 'REVIEW';
  return 'APPROVE';
}

/** Categorical chart slots (fixed order; validated for CVD separation on the #111827 surface). */
export const SERIES = ['#338CED', '#E76624', '#00A888'] as const;

/** Chart chrome tokens: text never wears a series colour. */
export const CHART = {
  textPrimary: '#E8ECF3',
  textSecondary: '#9AA4B5',
  grid: 'rgba(255,255,255,0.07)',
  baseline: 'rgba(255,255,255,0.22)',
  surface: '#111827',
} as const;

export type Accent = 'emerald' | 'amber' | 'rose' | 'cyan' | 'violet' | 'none';

export const ACCENT_RGB: Record<Exclude<Accent, 'none'>, string> = {
  emerald: '16, 185, 129',
  amber: '245, 158, 11',
  rose: '244, 63, 94',
  cyan: '6, 182, 212',
  violet: '139, 92, 246',
};

export const SLA = {
  elapsedMs: 40_000,
  p95Ms: 80,
} as const;

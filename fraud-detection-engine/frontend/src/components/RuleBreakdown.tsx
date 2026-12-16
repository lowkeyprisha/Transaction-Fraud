import { motion, useReducedMotion } from 'framer-motion';
import { Ban, CircleDashed, Flame } from 'lucide-react';
import type { RuleResult } from '../api/types';
import { RULE_ORDER, SERIES, ruleLabel } from '../lib/domain';
import { cn } from '../lib/cn';

interface RuleBreakdownProps {
  rules: RuleResult[];
  /** Optional rule weights (from the Rule Studio) to show "weight x severity". */
  weights?: Record<string, number>;
  compact?: boolean;
}

function sortRules(rules: RuleResult[]): RuleResult[] {
  const order = new Map<string, number>(RULE_ORDER.map((r, i) => [r, i]));
  return [...rules].sort((a, b) => (order.get(a.rule) ?? 99) - (order.get(b.rule) ?? 99));
}

/**
 * Per-rule contribution bars. Length = points contributed to the 0-100 score (weight x severity, rounded).
 * A single series, so a single hue; the label and number carry the identity.
 */
export function RuleBreakdown({ rules, weights, compact = false }: RuleBreakdownProps) {
  const reduce = useReducedMotion();
  const total = rules.reduce((sum, r) => sum + (r.triggered ? r.score : 0), 0);

  return (
    <div className="space-y-3">
      {sortRules(rules).map((rule, index) => {
        const width = Math.min(100, Math.max(0, rule.score));
        const weight = weights?.[rule.rule];
        return (
          <div key={rule.rule} className={cn('rounded-xl border border-white/[0.06] bg-white/[0.02]', compact ? 'p-3' : 'p-3.5')}>
            <div className="flex items-center justify-between gap-3">
              <div className="flex min-w-0 items-center gap-2">
                {!rule.enabled ? (
                  <Ban size={14} className="shrink-0 text-ink-muted" aria-hidden />
                ) : rule.triggered ? (
                  <Flame size={14} className="shrink-0 text-amber-400" aria-hidden />
                ) : (
                  <CircleDashed size={14} className="shrink-0 text-ink-muted" aria-hidden />
                )}
                <span className={cn('truncate text-sm font-medium', rule.enabled ? 'text-ink' : 'text-ink-muted')}>{ruleLabel(rule.rule)}</span>
                <span
                  className={cn(
                    'rounded-full px-1.5 py-px text-[10px] font-medium uppercase tracking-wider',
                    !rule.enabled ? 'bg-white/[0.04] text-ink-muted' : rule.triggered ? 'bg-amber-400/10 text-amber-200' : 'bg-white/[0.04] text-ink-secondary',
                  )}
                >
                  {!rule.enabled ? 'disabled' : rule.triggered ? 'triggered' : 'pass'}
                </span>
              </div>
              <div className="shrink-0 font-mono text-sm tabular-nums text-ink">
                {rule.triggered ? `+${rule.score}` : '0'}
                <span className="text-ink-muted"> pts</span>
              </div>
            </div>
            <div className="mt-2.5 h-2 overflow-hidden rounded-full bg-white/[0.05]" aria-hidden>
              <motion.div
                className="h-full rounded-r-[4px]"
                style={{ backgroundColor: SERIES[0] }}
                initial={reduce ? false : { width: 0 }}
                animate={{ width: `${rule.triggered ? width : 0}%` }}
                transition={{ type: 'spring', stiffness: 140, damping: 22, delay: reduce ? 0 : 0.15 + index * 0.07 }}
              />
            </div>
            <p className="mt-2 text-xs leading-relaxed text-ink-secondary">{rule.explanation}</p>
            {rule.triggered && (
              <p className="mt-1 font-mono text-[11px] text-ink-muted">
                {weight !== undefined ? `weight ${weight} × ` : ''}severity {rule.severity.toFixed(2)} = {rule.score} pts
              </p>
            )}
          </div>
        );
      })}
      <div className="flex items-center justify-between rounded-xl border border-dashed border-white/[0.08] px-3.5 py-2.5 text-xs text-ink-secondary">
        <span>Sum of contributions (clamped to 0-100)</span>
        <span className="font-mono tabular-nums text-ink">
          {total} → {Math.min(100, total)}
        </span>
      </div>
    </div>
  );
}

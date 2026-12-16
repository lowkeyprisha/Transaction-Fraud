import { ruleLabel } from '../lib/domain';

export function RuleChips({ rules, max = 3 }: { rules: string[]; max?: number }) {
  if (rules.length === 0) return <span className="text-ink-muted">-</span>;
  const shown = rules.slice(0, max);
  return (
    <span className="inline-flex flex-wrap gap-1">
      {shown.map((r) => (
        <span key={r} className="whitespace-nowrap rounded-md border border-white/[0.08] bg-white/[0.04] px-1.5 py-0.5 text-[10px] font-medium text-ink-secondary">
          {ruleLabel(r)}
        </span>
      ))}
      {rules.length > max && <span className="text-[10px] text-ink-muted">+{rules.length - max}</span>}
    </span>
  );
}

import { CircleCheck, OctagonX, TriangleAlert } from 'lucide-react';
import type { Decision } from '../api/types';
import { DECISION_COLORS, DECISION_LABELS } from '../lib/domain';
import { cn } from '../lib/cn';

const ICONS = {
  APPROVE: CircleCheck,
  REVIEW: TriangleAlert,
  BLOCK: OctagonX,
} as const;

export function DecisionIcon({ decision, size = 14, className }: { decision: Decision; size?: number; className?: string }) {
  const Icon = ICONS[decision];
  return <Icon size={size} strokeWidth={2.25} className={className} style={{ color: DECISION_COLORS[decision] }} aria-hidden />;
}

/** Status is never colour alone: icon + label, text stays in the ink token. */
export function DecisionBadge({ decision, size = 'sm', className }: { decision: Decision; size?: 'sm' | 'md'; className?: string }) {
  const color = DECISION_COLORS[decision];
  return (
    <span
      className={cn(
        'inline-flex items-center gap-1.5 rounded-full border font-medium text-ink',
        size === 'sm' ? 'px-2 py-0.5 text-[11px]' : 'px-2.5 py-1 text-xs',
        className,
      )}
      style={{ backgroundColor: `${color}1A`, borderColor: `${color}4D` }}
    >
      <DecisionIcon decision={decision} size={size === 'sm' ? 12 : 14} />
      {DECISION_LABELS[decision]}
    </span>
  );
}

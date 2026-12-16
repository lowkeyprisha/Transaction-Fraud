import type { ReactNode } from 'react';
import { useCountUp } from '../hooks/useCountUp';
import type { Accent } from '../lib/domain';
import { GlassCard } from './GlassCard';

interface KpiCardProps {
  label: string;
  value: number | null | undefined;
  format: (value: number) => string;
  icon: ReactNode;
  accent: Accent;
  caption?: ReactNode;
  footer?: ReactNode;
}

/** Stat tile: the number is the chart. Proportional figures for the hero value, count-up on change. */
export function KpiCard({ label, value, format, icon, accent, caption, footer }: KpiCardProps) {
  const animated = useCountUp(value ?? null);
  const known = value !== null && value !== undefined && !Number.isNaN(value);
  return (
    <GlassCard accent={accent} className="flex min-h-[148px] flex-col justify-between p-5">
      <div className="flex items-center justify-between">
        <span className="text-xs font-medium uppercase tracking-[0.08em] text-ink-secondary">{label}</span>
        <span className="flex h-8 w-8 items-center justify-center rounded-lg border border-white/[0.08] bg-white/[0.03] text-ink-secondary">
          {icon}
        </span>
      </div>
      <div className="mt-3">
        <div className="text-[2rem] font-semibold leading-none tracking-tight text-ink" aria-live="polite">
          {known ? format(animated) : <span className="text-ink-muted">--</span>}
        </div>
        {caption && <div className="mt-2 text-xs text-ink-secondary">{caption}</div>}
      </div>
      {footer && <div className="mt-3 border-t border-white/[0.06] pt-3 text-xs text-ink-secondary">{footer}</div>}
    </GlassCard>
  );
}

import type { ReactNode } from 'react';

export interface TooltipRow {
  name: string;
  value: string;
  color: string;
  /** 'line' for line/area series, 'rect' for bars and segments. */
  key?: 'line' | 'rect';
}

/** Chart tooltip: values lead (strong), series names follow; short stroke keys rather than filled boxes. */
export function ChartTooltipBox({ title, rows, footer }: { title?: ReactNode; rows: TooltipRow[]; footer?: ReactNode }) {
  return (
    <div className="min-w-[160px] rounded-lg border border-white/10 bg-[#0B1120]/95 px-3 py-2.5 shadow-xl backdrop-blur">
      {title && <div className="mb-1.5 text-[11px] text-ink-secondary">{title}</div>}
      <div className="space-y-1">
        {rows.map((row) => (
          <div key={row.name} className="flex items-center gap-2.5">
            <span aria-hidden className="inline-block h-[2px] w-3 rounded-full" style={{ backgroundColor: row.color, height: row.key === 'rect' ? 8 : 2, width: row.key === 'rect' ? 8 : 12, borderRadius: row.key === 'rect' ? 2 : 999 }} />
            <span className="font-mono text-[13px] font-semibold tabular-nums text-ink">{row.value}</span>
            <span className="text-[11px] text-ink-secondary">{row.name}</span>
          </div>
        ))}
      </div>
      {footer && <div className="mt-1.5 border-t border-white/[0.06] pt-1.5 text-[11px] text-ink-muted">{footer}</div>}
    </div>
  );
}

export function LegendItem({ color, label, shape = 'rect' }: { color: string; label: ReactNode; shape?: 'rect' | 'line' }) {
  return (
    <span className="inline-flex items-center gap-1.5 text-[11px] text-ink-secondary">
      <span aria-hidden className="inline-block" style={{ backgroundColor: color, width: shape === 'line' ? 14 : 10, height: shape === 'line' ? 2 : 10, borderRadius: shape === 'line' ? 999 : 3 }} />
      {label}
    </span>
  );
}

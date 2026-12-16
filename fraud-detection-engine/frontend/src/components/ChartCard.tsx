import { BarChart3, Table2 } from 'lucide-react';
import { createElement, useState, type ReactNode } from 'react';
import type { Accent } from '../lib/domain';
import { Segmented } from './controls';
import { CardHeader, GlassCard } from './GlassCard';

interface ChartCardProps {
  id: string;
  title: ReactNode;
  subtitle?: ReactNode;
  icon?: ReactNode;
  accent?: Accent;
  legend?: ReactNode;
  chart: ReactNode;
  table: ReactNode;
  className?: string;
  /** Dim the chart while a refetch is in flight instead of flashing a skeleton. */
  refreshing?: boolean;
}

/** Every chart ships a table view: values stay reachable without hovering. */
export function ChartCard({ id, title, subtitle, icon, accent = 'none', legend, chart, table, className, refreshing }: ChartCardProps) {
  const [mode, setMode] = useState<'chart' | 'table'>('chart');
  return createElement(
    GlassCard,
    { accent, lift: false, className },
    createElement(CardHeader, {
      title,
      subtitle,
      icon,
      actions: createElement(Segmented, {
        ariaLabel: 'View as',
        layoutId: `view-${id}`,
        value: mode,
        onChange: setMode,
        options: [
          { value: 'chart', label: createElement(BarChart3, { size: 13, 'aria-label': 'Chart' }) },
          { value: 'table', label: createElement(Table2, { size: 13, 'aria-label': 'Table' }) },
        ],
      }),
    }),
    legend && mode === 'chart'
      ? createElement('div', { className: 'flex flex-wrap items-center gap-x-4 gap-y-1 px-5 pt-3' }, legend)
      : null,
    createElement(
      'div',
      { className: 'px-3 pb-4 pt-2 transition-opacity duration-300', style: { opacity: refreshing ? 0.7 : 1 } },
      mode === 'chart' ? chart : createElement('div', { className: 'max-h-[300px] overflow-auto px-2' }, table),
    ),
  );
}

export function DataTable({ columns, rows }: { columns: string[]; rows: ReactNode[][] }) {
  return createElement(
    'table',
    { className: 'w-full text-left text-xs' },
    createElement(
      'thead',
      { className: 'sticky top-0 bg-surface' },
      createElement(
        'tr',
        { className: 'border-b border-white/[0.08] text-ink-secondary' },
        ...columns.map((column, index) =>
          createElement(
            'th',
            { key: column, className: index === 0 ? 'py-2 pr-3 font-medium' : 'py-2 pl-3 text-right font-medium' },
            column,
          ),
        ),
      ),
    ),
    createElement(
      'tbody',
      null,
      ...rows.map((row, rowIndex) =>
        createElement(
          'tr',
          { key: rowIndex, className: 'border-b border-white/[0.04] last:border-0' },
          ...row.map((cell, index) =>
            createElement(
              'td',
              {
                key: index,
                className: index === 0 ? 'py-2 pr-3 text-ink' : 'py-2 pl-3 text-right font-mono tabular-nums text-ink',
              },
              cell,
            ),
          ),
        ),
      ),
    ),
  );
}

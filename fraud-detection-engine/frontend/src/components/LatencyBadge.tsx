import { AnimatePresence, motion } from 'framer-motion';
import { Gauge } from 'lucide-react';
import { SLA } from '../lib/domain';
import { cn } from '../lib/cn';
import { StatusDot } from './StatusDot';

interface LatencyBadgeProps {
  ms: number | null | undefined;
  label?: string;
  targetMs?: number;
  detail?: string;
  className?: string;
}

/** Live telemetry pill: "Query Latency: 9.4 ms (p95 < 80ms)". Flashes whenever a new measurement lands. */
export function LatencyBadge({ ms, label = 'Query Latency', targetMs = SLA.p95Ms, detail, className }: LatencyBadgeProps) {
  const known = ms !== null && ms !== undefined && !Number.isNaN(ms);
  const within = known && ms < targetMs;
  return (
    <div
      className={cn(
        'inline-flex items-center gap-2 rounded-full border border-white/[0.08] bg-white/[0.03] py-1 pl-2.5 pr-3 text-xs text-ink-secondary',
        className,
      )}
      title={detail}
    >
      <StatusDot tone={!known ? 'idle' : within ? 'good' : 'critical'} pulse={false} />
      <Gauge size={13} className="text-ink-muted" aria-hidden />
      <span>{label}:</span>
      <span className="relative inline-flex min-w-[3.6rem] justify-end font-mono text-ink">
        <AnimatePresence mode="popLayout" initial={false}>
          <motion.span
            key={known ? ms.toFixed(2) : 'none'}
            initial={{ opacity: 0, y: -6 }}
            animate={{ opacity: 1, y: 0 }}
            exit={{ opacity: 0, y: 6 }}
            transition={{ duration: 0.2 }}
            className="tabular-nums"
          >
            {known ? `${ms < 10 ? ms.toFixed(2) : ms.toFixed(1)} ms` : '-- ms'}
          </motion.span>
        </AnimatePresence>
      </span>
      <span className="text-ink-muted">(p95 &lt; {targetMs}ms)</span>
    </div>
  );
}

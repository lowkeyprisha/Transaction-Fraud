import { cn } from '../lib/cn';

type Tone = 'good' | 'warning' | 'critical' | 'idle';

const TONES: Record<Tone, string> = {
  good: '#10B981',
  warning: '#F59E0B',
  critical: '#F43F5E',
  idle: '#64748B',
};

export function StatusDot({ tone, pulse = tone === 'good', className }: { tone: Tone; pulse?: boolean; className?: string }) {
  const color = TONES[tone];
  return (
    <span className={cn('relative inline-flex h-2.5 w-2.5', className)} aria-hidden>
      {pulse && <span className="absolute inline-flex h-full w-full animate-pulse-ring rounded-full" style={{ backgroundColor: color }} />}
      <span className="relative inline-flex h-2.5 w-2.5 rounded-full" style={{ backgroundColor: color, boxShadow: `0 0 10px ${color}` }} />
    </span>
  );
}

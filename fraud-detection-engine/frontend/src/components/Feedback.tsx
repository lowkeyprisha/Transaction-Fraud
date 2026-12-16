import { AlertOctagon, Inbox, RefreshCw } from 'lucide-react';
import type { ReactNode } from 'react';
import { errorMessage } from '../api/client';
import { cn } from '../lib/cn';

export function ErrorBanner({ error, onRetry, className }: { error: unknown; onRetry?: () => void; className?: string }) {
  if (!error) return null;
  return (
    <div role="alert" className={cn('flex items-center gap-3 rounded-xl border border-rose-500/30 bg-rose-500/[0.08] px-4 py-3 text-sm text-rose-100', className)}>
      <AlertOctagon size={16} className="shrink-0 text-rose-400" aria-hidden />
      <span className="min-w-0 flex-1">{errorMessage(error)}</span>
      {onRetry && (
        <button type="button" onClick={onRetry} className="inline-flex items-center gap-1.5 rounded-lg px-2 py-1 text-xs text-rose-100 hover:bg-rose-500/20">
          <RefreshCw size={12} aria-hidden /> Retry
        </button>
      )}
    </div>
  );
}

export function EmptyState({ title, description, icon }: { title: string; description?: ReactNode; icon?: ReactNode }) {
  return (
    <div className="flex flex-col items-center justify-center gap-2 px-6 py-12 text-center">
      <div className="flex h-10 w-10 items-center justify-center rounded-xl border border-white/[0.08] bg-white/[0.03] text-ink-muted">
        {icon ?? <Inbox size={18} aria-hidden />}
      </div>
      <p className="text-sm font-medium text-ink">{title}</p>
      {description && <p className="max-w-sm text-xs text-ink-secondary">{description}</p>}
    </div>
  );
}

export function Skeleton({ className }: { className?: string }) {
  return (
    <div
      className={cn('animate-shimmer rounded-lg', className)}
      style={{
        backgroundImage: 'linear-gradient(90deg, rgba(255,255,255,0.03) 0%, rgba(255,255,255,0.07) 50%, rgba(255,255,255,0.03) 100%)',
        backgroundSize: '200% 100%',
      }}
    />
  );
}

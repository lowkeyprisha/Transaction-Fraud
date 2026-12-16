import { AnimatePresence, motion } from 'framer-motion';
import { Check, Copy } from 'lucide-react';
import { useState } from 'react';
import { useClipboard } from '../hooks/useClipboard';
import { truncateHash } from '../lib/format';
import { cn } from '../lib/cn';

interface HashTextProps {
  value: string | null | undefined;
  head?: number;
  tail?: number;
  className?: string;
  label?: string;
}

/** Truncated hash/id in JetBrains Mono with a copy button and a full-value tooltip. */
export function HashText({ value, head = 8, tail = 6, className, label = 'hash' }: HashTextProps) {
  const { copied, copy } = useClipboard();
  const [hover, setHover] = useState(false);
  if (!value) return <span className="font-mono text-ink-muted">-</span>;

  return (
    <span
      className={cn('relative inline-flex items-center gap-1', className)}
      onMouseEnter={() => setHover(true)}
      onMouseLeave={() => setHover(false)}
    >
      <button
        type="button"
        onClick={(e) => {
          e.stopPropagation();
          void copy(value);
        }}
        onFocus={() => setHover(true)}
        onBlur={() => setHover(false)}
        className="group/hash inline-flex items-center gap-1.5 rounded-md px-1 py-0.5 font-mono text-[12px] text-ink transition-colors hover:bg-white/[0.06] focus:outline-none focus-visible:ring-1 focus-visible:ring-cyan-400/60"
        aria-label={`Copy ${label} ${value}`}
      >
        <span>{truncateHash(value, head, tail)}</span>
        {copied ? (
          <Check size={12} className="text-emerald-400" aria-hidden />
        ) : (
          <Copy size={12} className="text-ink-muted opacity-0 transition-opacity group-hover/hash:opacity-100" aria-hidden />
        )}
      </button>
      <AnimatePresence>
        {hover && (
          <motion.span
            role="tooltip"
            initial={{ opacity: 0, y: 4, scale: 0.98 }}
            animate={{ opacity: 1, y: 0, scale: 1 }}
            exit={{ opacity: 0, y: 4, scale: 0.98 }}
            transition={{ duration: 0.14 }}
            className="pointer-events-none absolute bottom-full left-0 z-50 mb-2 w-max max-w-[22rem] rounded-lg border border-white/10 bg-[#0B1120] px-3 py-2 text-left shadow-xl"
          >
            <span className="block break-all font-mono text-[11px] leading-relaxed text-ink">{value}</span>
            <span className="mt-1 block text-[10px] uppercase tracking-wider text-ink-muted">
              {copied ? 'Copied to clipboard' : 'Click to copy'}
            </span>
          </motion.span>
        )}
      </AnimatePresence>
    </span>
  );
}

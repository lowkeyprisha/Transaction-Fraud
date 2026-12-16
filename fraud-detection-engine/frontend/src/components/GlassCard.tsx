import { motion, type HTMLMotionProps } from 'framer-motion';
import { useCallback, useRef, type CSSProperties, type PointerEvent, type ReactNode } from 'react';
import { ACCENT_RGB, type Accent } from '../lib/domain';
import { cn } from '../lib/cn';
import { hoverSpring, riseItem } from '../lib/motion';

interface GlassCardProps extends Omit<HTMLMotionProps<'div'>, 'children'> {
  accent?: Accent;
  /** Lift on hover (y: -4, spring 300/24). Disable for large containers such as tables. */
  lift?: boolean;
  children?: ReactNode;
}

/**
 * Glass surface (#111827 at 72% over the obsidian canvas, 1px white/8% border). On hover it lifts and a
 * radial glow in the accent colour follows the pointer.
 */
export function GlassCard({ accent = 'none', lift = true, className, children, style, onPointerMove, ...rest }: GlassCardProps) {
  const ref = useRef<HTMLDivElement>(null);

  const handleMove = useCallback(
    (event: PointerEvent<HTMLDivElement>) => {
      const el = ref.current;
      if (el) {
        const rect = el.getBoundingClientRect();
        el.style.setProperty('--mx', `${event.clientX - rect.left}px`);
        el.style.setProperty('--my', `${event.clientY - rect.top}px`);
      }
      onPointerMove?.(event);
    },
    [onPointerMove],
  );

  const glow = accent === 'none' ? undefined : ACCENT_RGB[accent];

  return (
    <motion.div
      ref={ref}
      variants={riseItem}
      whileHover={lift ? { y: -4 } : undefined}
      transition={hoverSpring}
      onPointerMove={glow ? handleMove : onPointerMove}
      className={cn(
        'group relative isolate overflow-hidden rounded-2xl border border-white/[0.08] bg-surface/[0.72] shadow-glass backdrop-blur-xl',
        className,
      )}
      style={{ ...(glow ? ({ '--glow': glow } as CSSProperties) : {}), ...style }}
      {...rest}
    >
      {glow && (
        <>
          <div
            aria-hidden
            className="pointer-events-none absolute inset-0 -z-10 opacity-0 transition-opacity duration-300 group-hover:opacity-100"
            style={{
              background:
                'radial-gradient(380px circle at var(--mx, 50%) var(--my, 0%), rgba(var(--glow), 0.17), transparent 65%)',
            }}
          />
          <div
            aria-hidden
            className="pointer-events-none absolute inset-0 rounded-2xl opacity-0 transition-opacity duration-300 group-hover:opacity-100"
            style={{ boxShadow: 'inset 0 0 0 1px rgba(var(--glow), 0.32)' }}
          />
        </>
      )}
      {children}
    </motion.div>
  );
}

interface CardHeaderProps {
  title: ReactNode;
  subtitle?: ReactNode;
  icon?: ReactNode;
  actions?: ReactNode;
  className?: string;
}

export function CardHeader({ title, subtitle, icon, actions, className }: CardHeaderProps) {
  return (
    <div className={cn('flex items-start justify-between gap-4 px-5 pt-5', className)}>
      <div className="flex min-w-0 items-start gap-3">
        {icon && (
          <div className="mt-0.5 flex h-8 w-8 shrink-0 items-center justify-center rounded-lg border border-white/[0.08] bg-white/[0.03] text-ink-secondary">
            {icon}
          </div>
        )}
        <div className="min-w-0">
          <h3 className="truncate text-sm font-semibold tracking-tight text-ink">{title}</h3>
          {subtitle && <p className="mt-0.5 text-xs text-ink-secondary">{subtitle}</p>}
        </div>
      </div>
      {actions && <div className="flex shrink-0 items-center gap-2">{actions}</div>}
    </div>
  );
}

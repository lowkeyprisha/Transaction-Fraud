import { motion, useReducedMotion } from 'framer-motion';
import type { Decision } from '../api/types';
import { useCountUp } from '../hooks/useCountUp';
import { DECISION_BANDS, DECISION_COLORS, DECISION_LABELS } from '../lib/domain';
import { DecisionIcon } from './DecisionBadge';

const START = -135;
const SWEEP = 270;

function polar(cx: number, cy: number, r: number, deg: number) {
  const rad = (deg * Math.PI) / 180;
  return { x: cx + r * Math.sin(rad), y: cy - r * Math.cos(rad) };
}

function arc(cx: number, cy: number, r: number, from: number, to: number) {
  const a = polar(cx, cy, r, from);
  const b = polar(cx, cy, r, to);
  const large = to - from > 180 ? 1 : 0;
  return `M ${a.x.toFixed(3)} ${a.y.toFixed(3)} A ${r} ${r} 0 ${large} 1 ${b.x.toFixed(3)} ${b.y.toFixed(3)}`;
}

const angleFor = (score: number) => START + (SWEEP * Math.max(0, Math.min(100, score))) / 100;

interface RiskGaugeProps {
  score: number;
  decision: Decision;
  size?: number;
}

/** Radial 0-100 risk gauge. The faint track shows the APPROVE / REVIEW / BLOCK bands; the arc animates in. */
export function RiskGauge({ score, decision, size = 200 }: RiskGaugeProps) {
  const reduce = useReducedMotion();
  const shown = useCountUp(score, 1.2);
  const stroke = size * 0.075;
  const c = size / 2;
  const r = c - stroke;
  const color = DECISION_COLORS[decision];
  const gapDeg = 1.6;
  const end = polar(c, c, r, angleFor(score));

  return (
    <div className="relative" style={{ width: size, height: size }} role="img" aria-label={`Risk score ${score} of 100, decision ${DECISION_LABELS[decision]}`}>
      <svg width={size} height={size} viewBox={`0 0 ${size} ${size}`} className="overflow-visible">
        <defs>
          <filter id="gauge-glow" x="-50%" y="-50%" width="200%" height="200%">
            <feGaussianBlur stdDeviation={stroke * 0.45} result="blur" />
            <feMerge>
              <feMergeNode in="blur" />
              <feMergeNode in="SourceGraphic" />
            </feMerge>
          </filter>
        </defs>
        {DECISION_BANDS.map((band) => (
          <path
            key={band.decision}
            d={arc(c, c, r, angleFor(band.from) + (band.from === 0 ? 0 : gapDeg / 2), angleFor(band.to + 1) - (band.to === 100 ? 0 : gapDeg / 2))}
            fill="none"
            stroke={DECISION_COLORS[band.decision]}
            strokeOpacity={0.16}
            strokeWidth={stroke}
          />
        ))}
        {[40, 70].map((t) => {
          const p1 = polar(c, c, r + stroke * 0.85, angleFor(t));
          const p2 = polar(c, c, r + stroke * 1.45, angleFor(t));
          const label = polar(c, c, r + stroke * 2.3, angleFor(t));
          return (
            <g key={t}>
              <line x1={p1.x} y1={p1.y} x2={p2.x} y2={p2.y} stroke="rgba(255,255,255,0.35)" strokeWidth={1.5} />
              <text x={label.x} y={label.y} fill="#9AA4B5" fontSize={size * 0.05} textAnchor="middle" dominantBaseline="middle" fontFamily="JetBrains Mono Variable, monospace">
                {t}
              </text>
            </g>
          );
        })}
        {score > 0 && (
          <motion.path
            d={arc(c, c, r, START, angleFor(score))}
            fill="none"
            stroke={color}
            strokeWidth={stroke}
            strokeLinecap="round"
            filter="url(#gauge-glow)"
            initial={reduce ? false : { pathLength: 0 }}
            animate={{ pathLength: 1 }}
            transition={{ duration: 1.2, ease: [0.16, 1, 0.3, 1] }}
          />
        )}
        {score > 0 && (
          <motion.circle
            cx={end.x}
            cy={end.y}
            r={stroke * 0.32}
            fill="#0B1120"
            initial={reduce ? false : { opacity: 0 }}
            animate={{ opacity: 1 }}
            transition={{ delay: 1.0, duration: 0.3 }}
          />
        )}
      </svg>
      <div className="absolute inset-0 flex flex-col items-center justify-center">
        <div className="flex items-baseline gap-1">
          <span className="font-semibold leading-none tracking-tight text-ink" style={{ fontSize: size * 0.24 }}>
            {Math.round(shown)}
          </span>
          <span className="text-ink-muted" style={{ fontSize: size * 0.075 }}>
            /100
          </span>
        </div>
        <div className="mt-2 flex items-center gap-1.5 text-xs font-medium uppercase tracking-[0.12em] text-ink">
          <DecisionIcon decision={decision} size={14} />
          {DECISION_LABELS[decision]}
        </div>
      </div>
    </div>
  );
}

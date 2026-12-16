import { motion, useReducedMotion } from 'framer-motion';

interface Point {
  lat: number;
  lon: number;
  label?: string;
}

interface GeoTraceProps {
  to: Point;
  from?: Point | null;
  /** Colour of the travel path; status red for impossible travel. */
  pathColor?: string;
}

const W = 360;
const H = 180;
const project = (p: Point) => ({ x: p.lon + 180, y: 90 - p.lat });

/**
 * Equirectangular graticule (no basemap tiles needed offline) with the previous and current transaction
 * locations and the travel arc between them.
 */
export function GeoTrace({ to, from, pathColor = '#DC3C3D' }: GeoTraceProps) {
  const reduce = useReducedMotion();
  const b = project(to);
  const a = from ? project(from) : null;

  let path: string | null = null;
  if (a) {
    const mx = (a.x + b.x) / 2;
    const my = (a.y + b.y) / 2;
    const dist = Math.hypot(b.x - a.x, b.y - a.y);
    const lift = Math.min(40, dist * 0.28);
    path = `M ${a.x} ${a.y} Q ${mx} ${my - lift} ${b.x} ${b.y}`;
  }

  const meridians = Array.from({ length: 13 }, (_, i) => i * 30);
  const parallels = Array.from({ length: 7 }, (_, i) => i * 30);

  return (
    <div className="overflow-hidden rounded-xl border border-white/[0.06] bg-[#0A101D]">
      <svg viewBox={`-6 -6 ${W + 12} ${H + 12}`} className="block h-auto w-full" role="img" aria-label={from ? `Travel from ${from.label ?? 'previous location'} to ${to.label ?? 'current location'}` : `Location ${to.label ?? ''}`}>
        <defs>
          <pattern id="geo-dots" width="6" height="6" patternUnits="userSpaceOnUse">
            <circle cx="3" cy="3" r="0.55" fill="rgba(255,255,255,0.07)" />
          </pattern>
          <radialGradient id="geo-ping" cx="50%" cy="50%" r="50%">
            <stop offset="0%" stopColor="#22D3EE" stopOpacity="0.55" />
            <stop offset="100%" stopColor="#22D3EE" stopOpacity="0" />
          </radialGradient>
        </defs>
        <rect x={0} y={0} width={W} height={H} fill="url(#geo-dots)" />
        {meridians.map((x) => (
          <line key={`m${x}`} x1={x} y1={0} x2={x} y2={H} stroke="rgba(255,255,255,0.05)" strokeWidth={0.4} />
        ))}
        {parallels.map((y) => (
          <line key={`p${y}`} x1={0} y1={y} x2={W} y2={y} stroke={y === 90 ? 'rgba(255,255,255,0.14)' : 'rgba(255,255,255,0.05)'} strokeWidth={y === 90 ? 0.6 : 0.4} />
        ))}
        {path && (
          <motion.path
            d={path}
            fill="none"
            stroke={pathColor}
            strokeWidth={1.4}
            strokeDasharray="3 2.5"
            initial={reduce ? false : { pathLength: 0, opacity: 0 }}
            animate={{ pathLength: 1, opacity: 1 }}
            transition={{ duration: 1.1, ease: 'easeInOut' }}
          />
        )}
        {a && (
          <g>
            <circle cx={a.x} cy={a.y} r={2.6} fill="#9AA4B5" stroke="#0A101D" strokeWidth={1} />
            {from?.label && (
              <text x={a.x} y={a.y - 5.5} fill="#9AA4B5" fontSize={7} textAnchor="middle" fontFamily="JetBrains Mono Variable, monospace">
                {from.label}
              </text>
            )}
          </g>
        )}
        <g>
          <motion.circle
            cx={b.x}
            cy={b.y}
            r={10}
            fill="url(#geo-ping)"
            initial={{ scale: 0.4, opacity: 0.9 }}
            animate={reduce ? { opacity: 0.6 } : { scale: [0.4, 1.4], opacity: [0.9, 0] }}
            transition={reduce ? undefined : { duration: 1.8, repeat: Infinity, ease: 'easeOut' }}
            style={{ transformOrigin: `${b.x}px ${b.y}px` }}
          />
          <circle cx={b.x} cy={b.y} r={3} fill="#22D3EE" stroke="#0A101D" strokeWidth={1} />
          {to.label && (
            <text x={b.x} y={b.y - 6.5} fill="#E8ECF3" fontSize={7.5} fontWeight={600} textAnchor="middle" fontFamily="JetBrains Mono Variable, monospace">
              {to.label}
            </text>
          )}
        </g>
      </svg>
    </div>
  );
}

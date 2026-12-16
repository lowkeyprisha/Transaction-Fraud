import { animate, useMotionValue, useReducedMotion } from 'framer-motion';
import { useEffect, useState } from 'react';

/** Animates from the previously shown value to `target`; respects prefers-reduced-motion. */
export function useCountUp(target: number | null | undefined, duration = 1.1): number {
  const reduce = useReducedMotion();
  const motionValue = useMotionValue(0);
  const [display, setDisplay] = useState(0);

  useEffect(() => motionValue.on('change', (v) => setDisplay(v)), [motionValue]);

  useEffect(() => {
    if (target === null || target === undefined || Number.isNaN(target)) return;
    if (reduce) {
      motionValue.set(target);
      return;
    }
    const controls = animate(motionValue, target, { duration, ease: [0.16, 1, 0.3, 1] });
    return () => controls.stop();
  }, [target, duration, reduce, motionValue]);

  return display;
}

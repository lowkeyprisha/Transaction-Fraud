import { motion } from 'framer-motion';
import { staggerContainer } from '../lib/motion';
import { BenchmarkPanel } from './BenchmarkPanel';
import { ScoringSimulator } from './ScoringSimulator';

export function SimulatorView() {
  return (
    <motion.div className="grid grid-cols-1 gap-5 xl:grid-cols-2" initial="hidden" animate="show" variants={staggerContainer}>
      <ScoringSimulator />
      <BenchmarkPanel />
    </motion.div>
  );
}

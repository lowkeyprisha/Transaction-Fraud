import type { Config } from 'tailwindcss';

export default {
  content: ['./index.html', './src/**/*.{ts,tsx}'],
  theme: {
    extend: {
      colors: {
        canvas: '#090D16',
        surface: {
          DEFAULT: '#111827',
          raised: '#161F31',
          sunken: '#0C1220',
        },
        line: 'rgba(255,255,255,0.08)',
        ink: {
          DEFAULT: '#E8ECF3',
          secondary: '#9AA4B5',
          muted: '#6B778C',
        },
        // Reserved status palette (decisions). Always shipped with an icon + label, never colour alone.
        status: {
          good: '#0AAC23',
          warning: '#FBB315',
          serious: '#F18A59',
          critical: '#DC3C3D',
        },
        // Categorical chart slots, fixed order, validated against the #111827 surface.
        series: {
          1: '#338CED',
          2: '#E76624',
          3: '#00A888',
        },
      },
      fontFamily: {
        sans: ['"Inter Variable"', 'Inter', 'ui-sans-serif', 'system-ui', 'sans-serif'],
        mono: ['"JetBrains Mono Variable"', '"JetBrains Mono"', 'ui-monospace', 'SFMono-Regular', 'monospace'],
      },
      borderColor: {
        DEFAULT: 'rgba(255,255,255,0.08)',
      },
      boxShadow: {
        glass: '0 1px 0 0 rgba(255,255,255,0.04) inset, 0 20px 40px -24px rgba(0,0,0,0.65)',
        drawer: '-32px 0 64px -24px rgba(0,0,0,0.7)',
      },
      keyframes: {
        'pulse-ring': {
          '0%': { transform: 'scale(0.9)', opacity: '0.7' },
          '80%, 100%': { transform: 'scale(2.4)', opacity: '0' },
        },
        shimmer: {
          '0%': { backgroundPosition: '-200% 0' },
          '100%': { backgroundPosition: '200% 0' },
        },
      },
      animation: {
        'pulse-ring': 'pulse-ring 1.8s cubic-bezier(0.2, 0.6, 0.4, 1) infinite',
        shimmer: 'shimmer 1.6s linear infinite',
      },
    },
  },
  plugins: [],
} satisfies Config;

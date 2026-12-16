import type { ScoreRequest } from '../api/types';

export type ScenarioId = 'normal' | 'velocity' | 'travel' | 'spike' | 'duplicate';

export interface Scenario {
  id: ScenarioId;
  name: string;
  tagline: string;
  expectation: string;
  /** Builds the history to replay (backdated event times) and the final transaction to score. */
  build: (now: number) => { warmups: ScoreRequest[]; final: ScoreRequest };
}

const CITIES = {
  newYork: { latitude: 40.7128, longitude: -74.006, countryCode: 'US', currency: 'USD', ip: '198.51.100.24' },
  singapore: { latitude: 1.3521, longitude: 103.8198, countryCode: 'SG', currency: 'SGD', ip: '203.0.113.77' },
  london: { latitude: 51.5072, longitude: -0.1276, countryCode: 'GB', currency: 'GBP', ip: '192.0.2.41' },
  berlin: { latitude: 52.52, longitude: 13.405, countryCode: 'DE', currency: 'EUR', ip: '192.0.2.188' },
} as const;

type City = (typeof CITIES)[keyof typeof CITIES];

function token(): string {
  return Math.random().toString(36).slice(2, 6).toUpperCase().padEnd(4, 'X');
}

function tx(accountId: string, city: City, merchantId: string, merchantCategory: string, amount: number, at: number, deviceId: string): ScoreRequest {
  return {
    accountId,
    merchantId,
    merchantCategory,
    amount: Math.round(amount * 100) / 100,
    currency: city.currency,
    latitude: city.latitude,
    longitude: city.longitude,
    countryCode: city.countryCode,
    ipAddress: city.ip,
    deviceId,
    createdAt: new Date(at).toISOString(),
  };
}

const MIN = 60_000;
const HOUR = 60 * MIN;
const DAY = 24 * HOUR;

export const SCENARIOS: Scenario[] = [
  {
    id: 'normal',
    name: 'Normal Purchase',
    tagline: 'Grocery run in line with 5 days of history',
    expectation: 'Approve · score 0',
    build: (now) => {
      const acc = `SIM-${token()}-NRM`;
      const history = [42.1, 58.9, 37.5, 71.2, 49.99, 55.3];
      const cats = ['GROCERY', 'RESTAURANT', 'GROCERY', 'FUEL', 'PHARMACY', 'RESTAURANT'];
      const warmups = history.map((amount, i) => tx(acc, CITIES.newYork, `M-00${110 + i}`, cats[i], amount, now - (6 - i) * 19 * HOUR, 'dev-ny-01'));
      return { warmups, final: tx(acc, CITIES.newYork, 'M-00117', 'GROCERY', 64.2, now, 'dev-ny-01') };
    },
  },
  {
    id: 'velocity',
    name: 'Velocity Attack',
    tagline: '8 card-testing charges in 35 seconds',
    expectation: 'Review · velocity burst',
    build: (now) => {
      const acc = `SIM-${token()}-VEL`;
      const amounts = [1.0, 4.99, 2.5, 9.99, 1.0, 3.75, 7.2];
      const warmups = amounts.map((amount, i) => tx(acc, CITIES.london, `M-009${10 + i}`, 'ONLINE_RETAIL', amount, now - (7 - i) * 5_000, 'dev-bot-7f'));
      return { warmups, final: tx(acc, CITIES.london, 'M-00917', 'ONLINE_RETAIL', 1.0, now, 'dev-bot-7f') };
    },
  },
  {
    id: 'travel',
    name: 'Impossible Travel',
    tagline: 'New York, then Singapore 20 minutes later',
    expectation: 'Block · geo mismatch',
    build: (now) => {
      const acc = `SIM-${token()}-GEO`;
      const warmups = [
        tx(acc, CITIES.newYork, 'M-00201', 'RESTAURANT', 54.1, now - 3 * DAY, 'dev-ny-22'),
        tx(acc, CITIES.newYork, 'M-00202', 'GROCERY', 88.4, now - DAY, 'dev-ny-22'),
        tx(acc, CITIES.newYork, 'M-00203', 'RESTAURANT', 84.2, now - 20 * MIN, 'dev-ny-22'),
      ];
      return { warmups, final: tx(acc, CITIES.singapore, 'M-00777', 'ELECTRONICS', 129.99, now, 'dev-sg-90') };
    },
  },
  {
    id: 'spike',
    name: 'Amount Spike',
    tagline: '$4,850 electronics after a $25-$75 baseline',
    expectation: 'Block · amount anomaly',
    build: (now) => {
      const acc = `SIM-${token()}-AMT`;
      const history = [32.4, 48.1, 25.0, 61.75, 44.9, 39.6, 72.3, 51.2];
      const warmups = history.map((amount, i) => tx(acc, CITIES.london, `M-00${300 + i}`, i % 2 ? 'RESTAURANT' : 'GROCERY', amount, now - (8 - i) * 29 * HOUR, 'dev-ldn-4'));
      return { warmups, final: tx(acc, CITIES.london, 'M-00399', 'ELECTRONICS', 4850, now, 'dev-ldn-4') };
    },
  },
  {
    id: 'duplicate',
    name: 'Duplicate Swipe',
    tagline: 'Identical €38.50 charge 25 seconds apart',
    expectation: 'Review · duplicate',
    build: (now) => {
      const acc = `SIM-${token()}-DUP`;
      const warmups = [
        tx(acc, CITIES.berlin, 'M-00510', 'GROCERY', 22.4, now - 2 * DAY, 'dev-ber-3'),
        tx(acc, CITIES.berlin, 'M-00511', 'RESTAURANT', 38.5, now - 25_000, 'dev-ber-3'),
      ];
      return { warmups, final: tx(acc, CITIES.berlin, 'M-00511', 'RESTAURANT', 38.5, now, 'dev-ber-3') };
    },
  },
];

export const MERCHANT_CATEGORIES = [
  'GROCERY',
  'RESTAURANT',
  'FUEL',
  'ONLINE_RETAIL',
  'ELECTRONICS',
  'TRAVEL',
  'ENTERTAINMENT',
  'PHARMACY',
  'APPAREL',
  'UTILITIES',
  'SUBSCRIPTION',
  'CRYPTO_EXCHANGE',
  'WIRE_TRANSFER',
  'GAMBLING',
];

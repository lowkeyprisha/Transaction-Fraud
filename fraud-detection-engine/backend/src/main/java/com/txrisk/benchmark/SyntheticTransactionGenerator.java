package com.txrisk.benchmark;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.SplittableRandom;

import org.springframework.stereotype.Component;

import com.txrisk.common.GeoUtils;
import com.txrisk.common.Tsid;
import com.txrisk.domain.Transaction;

/**
 * Generates realistic synthetic card traffic: a population of accounts with a home city, a spending
 * profile (log-normal amounts), favourite merchants and a diurnal activity curve in local time, plus
 * ~4% injected fraud scenarios (velocity bursts, impossible travel, duplicate swipes, amount spikes).
 * Each transaction is labelled so the benchmark can report detection recall and precision.
 *
 * <p>Generation is deterministic for a given seed. Account IDs carry a per-run tag so that repeated
 * benchmark runs form independent cohorts whose event-time windows never interleave.
 */
@Component
public class SyntheticTransactionGenerator {

    public enum Scenario { NONE, VELOCITY_BURST, IMPOSSIBLE_TRAVEL, DUPLICATE, AMOUNT_SPIKE }

    public record SyntheticTransaction(Transaction transaction, Scenario scenario, boolean expectedFraud) {
    }

    public record GeneratedBatch(
            String runTag,
            List<SyntheticTransaction> transactions,
            Map<Scenario, Integer> scenarioTransactions,
            int expectedFraudCount,
            List<String> accountIds) {
    }

    record City(String name, String country, double lat, double lon) {
    }

    private record Category(String code, double weight, double amountFactor) {
    }

    private record Merchant(String id, String category, double amountFactor) {
    }

    private record Account(String id, City home, double baseAmount, int[] favourites, String deviceId,
                           String ipPrefix, int utcOffsetHours) {
    }

    static final List<City> CITIES = List.of(
            new City("New York", "US", 40.7128, -74.0060),
            new City("San Francisco", "US", 37.7749, -122.4194),
            new City("Chicago", "US", 41.8781, -87.6298),
            new City("Toronto", "CA", 43.6532, -79.3832),
            new City("Mexico City", "MX", 19.4326, -99.1332),
            new City("Sao Paulo", "BR", -23.5505, -46.6333),
            new City("Buenos Aires", "AR", -34.6037, -58.3816),
            new City("London", "GB", 51.5074, -0.1278),
            new City("Paris", "FR", 48.8566, 2.3522),
            new City("Berlin", "DE", 52.5200, 13.4050),
            new City("Madrid", "ES", 40.4168, -3.7038),
            new City("Amsterdam", "NL", 52.3676, 4.9041),
            new City("Stockholm", "SE", 59.3293, 18.0686),
            new City("Istanbul", "TR", 41.0082, 28.9784),
            new City("Lagos", "NG", 6.5244, 3.3792),
            new City("Nairobi", "KE", -1.2921, 36.8219),
            new City("Johannesburg", "ZA", -26.2041, 28.0473),
            new City("Dubai", "AE", 25.2048, 55.2708),
            new City("Mumbai", "IN", 19.0760, 72.8777),
            new City("Bangkok", "TH", 13.7563, 100.5018),
            new City("Singapore", "SG", 1.3521, 103.8198),
            new City("Hong Kong", "HK", 22.3193, 114.1694),
            new City("Seoul", "KR", 37.5665, 126.9780),
            new City("Tokyo", "JP", 35.6762, 139.6503),
            new City("Sydney", "AU", -33.8688, 151.2093));

    private static final List<Category> CATEGORIES = List.of(
            new Category("GROCERY", 20, 1.0),
            new Category("RESTAURANT", 15, 0.8),
            new Category("FUEL", 9, 0.9),
            new Category("ONLINE_RETAIL", 15, 1.2),
            new Category("ELECTRONICS", 5, 1.8),
            new Category("TRAVEL", 4, 2.0),
            new Category("ENTERTAINMENT", 6, 0.6),
            new Category("PHARMACY", 6, 0.5),
            new Category("APPAREL", 8, 1.3),
            new Category("UTILITIES", 5, 1.2),
            new Category("SUBSCRIPTION", 4, 0.3),
            new Category("CRYPTO_EXCHANGE", 1.2, 1.5),
            new Category("WIRE_TRANSFER", 1.0, 1.8),
            new Category("GAMBLING", 0.8, 1.0));

    private static final String[] HIGH_RISK = {"CRYPTO_EXCHANGE", "WIRE_TRANSFER", "GAMBLING"};
    private static final String[] CARD_TESTING = {"ONLINE_RETAIL", "SUBSCRIPTION", "ELECTRONICS", "ENTERTAINMENT"};
    private static final String[] BIG_TICKET = {"ELECTRONICS", "TRAVEL", "ONLINE_RETAIL", "APPAREL"};

    /** Relative activity by local hour of day (quiet nights, evening peak). */
    private static final double[] DIURNAL = {0.30, 0.20, 0.15, 0.10, 0.10, 0.20, 0.50, 1.00, 1.50, 1.80, 2.00,
            2.20, 2.50, 2.30, 2.00, 2.00, 2.10, 2.40, 2.60, 2.50, 2.10, 1.60, 1.10, 0.60};
    private static final double DIURNAL_MAX = 2.60;
    private static final int MERCHANT_COUNT = 800;

    private final Tsid tsid;

    public SyntheticTransactionGenerator(Tsid tsid) {
        this.tsid = tsid;
    }

    public GeneratedBatch generate(int count, int accountCount, double fraudRatio, Instant end, Duration span,
                                   long seed) {
        SplittableRandom rnd = new SplittableRandom(seed);
        String runTag = runTag(rnd);
        List<Merchant> merchants = merchants(new SplittableRandom(42)); // stable merchant universe
        List<Account> accounts = accounts(rnd, runTag, Math.max(1, accountCount), merchants.size());
        Instant start = end.minus(span);
        long spanMillis = span.toMillis();

        List<SyntheticTransaction> out = new ArrayList<>(count);
        Map<Scenario, Integer> scenarioCounts = new EnumMap<>(Scenario.class);
        int expectedFraud = 0;

        int fraudBudget = (int) Math.round(count * Math.max(0.0, Math.min(0.5, fraudRatio)));
        int[] budgets = {
                (int) Math.round(fraudBudget * 0.40), // velocity bursts
                (int) Math.round(fraudBudget * 0.20), // impossible travel
                (int) Math.round(fraudBudget * 0.20), // duplicates
                0};                                   // spikes take the remainder
        budgets[3] = fraudBudget - budgets[0] - budgets[1] - budgets[2];

        // Fraud happens after the account has some history (first 30% of the window is clean).
        long fraudFrom = start.toEpochMilli() + (long) (spanMillis * 0.30);
        long fraudTo = end.toEpochMilli() - 15 * 60_000L;

        // 1. Velocity bursts (card testing): 8-12 small charges a few seconds apart.
        int used = 0;
        while (used < budgets[0]) {
            Account a = pick(rnd, accounts);
            int size = Math.min(8 + rnd.nextInt(5), budgets[0] - used);
            if (size < 6) {
                break;
            }
            long t = between(rnd, fraudFrom, fraudTo);
            String device = "dev-" + hex(rnd, 8);
            String ip = randomIp(rnd);
            for (int i = 0; i < size; i++) {
                Merchant m = merchantOf(rnd, merchants, CARD_TESTING);
                double amount = 1 + rnd.nextDouble() * 48;
                Transaction tx = tx(a, m, amount, a.home(), jitter(rnd), ip, device, t);
                boolean attack = i >= 5; // the 6th+ charge inside the window is the detectable part
                out.add(new SyntheticTransaction(tx, Scenario.VELOCITY_BURST, attack));
                expectedFraud += attack ? 1 : 0;
                t += 2_000 + rnd.nextInt(7_000);
            }
            used += size;
        }
        scenarioCounts.put(Scenario.VELOCITY_BURST, used);

        // 2. Impossible travel: a normal purchase at home, then a card-present purchase on another continent.
        used = 0;
        while (used + 2 <= budgets[1]) {
            Account a = pick(rnd, accounts);
            long t0 = between(rnd, fraudFrom, fraudTo);
            Merchant fav = merchants.get(a.favourites()[rnd.nextInt(a.favourites().length)]);
            out.add(new SyntheticTransaction(tx(a, fav, normalAmount(rnd, a, fav), a.home(), jitter(rnd),
                    a.ipPrefix() + rnd.nextInt(256), a.deviceId(), t0), Scenario.IMPOSSIBLE_TRAVEL, false));
            City far = farCity(rnd, a.home());
            Merchant m = merchantOf(rnd, merchants, BIG_TICKET);
            long t1 = t0 + (3 + rnd.nextInt(43)) * 60_000L;
            out.add(new SyntheticTransaction(tx(a, m, a.baseAmount() * (2 + rnd.nextDouble() * 6), far, jitter(rnd),
                    randomIp(rnd), "dev-" + hex(rnd, 8), t1), Scenario.IMPOSSIBLE_TRAVEL, true));
            expectedFraud++;
            used += 2;
        }
        scenarioCounts.put(Scenario.IMPOSSIBLE_TRAVEL, used);

        // 3. Duplicate swipes / replays: the same charge repeated 1-2 times within 90 seconds.
        used = 0;
        while (used + 2 <= budgets[2]) {
            Account a = pick(rnd, accounts);
            long t = between(rnd, fraudFrom, fraudTo);
            Merchant fav = merchants.get(a.favourites()[rnd.nextInt(a.favourites().length)]);
            double amount = normalAmount(rnd, a, fav);
            int copies = Math.min(1 + rnd.nextInt(2), budgets[2] - used - 1);
            out.add(new SyntheticTransaction(tx(a, fav, amount, a.home(), jitter(rnd), a.ipPrefix() + rnd.nextInt(256),
                    a.deviceId(), t), Scenario.DUPLICATE, false));
            for (int c = 0; c < copies; c++) {
                t += 4_000 + rnd.nextInt(86_000);
                out.add(new SyntheticTransaction(tx(a, fav, amount, a.home(), jitter(rnd),
                        a.ipPrefix() + rnd.nextInt(256), a.deviceId(), t), Scenario.DUPLICATE, true));
                expectedFraud++;
            }
            used += 1 + copies;
        }
        scenarioCounts.put(Scenario.DUPLICATE, used);

        // 4. Amount spikes: 12-40x the usual ticket or > $10K, often at night or at high-risk merchants.
        used = 0;
        while (used < budgets[3]) {
            Account a = pick(rnd, accounts);
            long t = between(rnd, fraudFrom, fraudTo);
            if (rnd.nextDouble() < 0.5) {
                t = atLocalNight(rnd, t, a.utcOffsetHours());
                if (t > fraudTo) {
                    t -= 86_400_000L; // keep the event inside the generated window
                }
            }
            Merchant m = rnd.nextDouble() < 0.4 ? merchantOf(rnd, merchants, HIGH_RISK)
                    : merchantOf(rnd, merchants, BIG_TICKET);
            double amount = rnd.nextDouble() < 0.5
                    ? 10_000 + rnd.nextDouble() * 35_000
                    : Math.max(a.baseAmount() * (12 + rnd.nextDouble() * 28), 600);
            out.add(new SyntheticTransaction(tx(a, m, amount, a.home(), jitter(rnd), a.ipPrefix() + rnd.nextInt(256),
                    rnd.nextDouble() < 0.5 ? a.deviceId() : "dev-" + hex(rnd, 8), t), Scenario.AMOUNT_SPIKE, true));
            expectedFraud++;
            used++;
        }
        scenarioCounts.put(Scenario.AMOUNT_SPIKE, used);

        // 5. Legitimate background traffic fills the rest.
        int normalCount = Math.max(0, count - out.size());
        for (int i = 0; i < normalCount; i++) {
            Account a = pick(rnd, accounts);
            long t = diurnalTime(rnd, start.toEpochMilli(), spanMillis, a.utcOffsetHours());
            Merchant m = rnd.nextDouble() < 0.8
                    ? merchants.get(a.favourites()[rnd.nextInt(a.favourites().length)])
                    : merchants.get(rnd.nextInt(merchants.size()));
            out.add(new SyntheticTransaction(tx(a, m, normalAmount(rnd, a, m), a.home(), jitter(rnd),
                    a.ipPrefix() + rnd.nextInt(256), a.deviceId(), t), Scenario.NONE, false));
        }
        scenarioCounts.put(Scenario.NONE, normalCount);

        out.sort(Comparator.comparing(s -> s.transaction().getCreatedAt()));
        return new GeneratedBatch(runTag, out, scenarioCounts, expectedFraud,
                accounts.stream().map(Account::id).toList());
    }

    private Transaction tx(Account a, Merchant m, double amount, City city, double[] jitter, String ip,
                           String deviceId, long epochMillis) {
        return new Transaction(tsid.next(), a.id(), m.id(), m.category(),
                BigDecimal.valueOf(Math.max(1.0, amount)).setScale(2, RoundingMode.HALF_UP), "USD",
                round6(city.lat() + jitter[0]), round6(city.lon() + jitter[1]), city.country(), ip, deviceId,
                Instant.ofEpochMilli(epochMillis));
    }

    private static double normalAmount(SplittableRandom rnd, Account a, Merchant m) {
        double logNormal = Math.exp(0.5 * gaussian(rnd));
        return a.baseAmount() * m.amountFactor() * logNormal;
    }

    private static List<Merchant> merchants(SplittableRandom rnd) {
        double totalWeight = CATEGORIES.stream().mapToDouble(Category::weight).sum();
        List<Merchant> merchants = new ArrayList<>(MERCHANT_COUNT);
        for (int i = 1; i <= MERCHANT_COUNT; i++) {
            double r = rnd.nextDouble() * totalWeight;
            Category chosen = CATEGORIES.get(0);
            for (Category c : CATEGORIES) {
                r -= c.weight();
                if (r <= 0) {
                    chosen = c;
                    break;
                }
            }
            merchants.add(new Merchant(String.format(Locale.ROOT, "M-%05d", i), chosen.code(), chosen.amountFactor()));
        }
        return merchants;
    }

    private static List<Account> accounts(SplittableRandom rnd, String runTag, int count, int merchantCount) {
        List<Account> accounts = new ArrayList<>(count);
        for (int i = 1; i <= count; i++) {
            City home = CITIES.get(rnd.nextInt(CITIES.size()));
            double base = Math.exp(Math.log(20) + rnd.nextDouble() * (Math.log(250) - Math.log(20)));
            if (rnd.nextDouble() < 0.05) {
                base *= 4; // high spenders
            }
            int[] favourites = new int[6 + rnd.nextInt(10)];
            for (int f = 0; f < favourites.length; f++) {
                favourites[f] = rnd.nextInt(merchantCount);
            }
            String ipPrefix = (11 + rnd.nextInt(200)) + "." + rnd.nextInt(256) + "." + rnd.nextInt(256) + ".";
            accounts.add(new Account(String.format(Locale.ROOT, "ACC-%s-%04d", runTag, i), home, base, favourites,
                    "dev-" + hex(rnd, 8), ipPrefix, (int) Math.round(home.lon() / 15.0)));
        }
        return accounts;
    }

    private static Merchant merchantOf(SplittableRandom rnd, List<Merchant> merchants, String[] categories) {
        String wanted = categories[rnd.nextInt(categories.length)];
        for (int attempt = 0; attempt < 400; attempt++) {
            Merchant m = merchants.get(rnd.nextInt(merchants.size()));
            if (m.category().equals(wanted)) {
                return m;
            }
        }
        return merchants.get(rnd.nextInt(merchants.size()));
    }

    private static City farCity(SplittableRandom rnd, City home) {
        while (true) {
            City c = CITIES.get(rnd.nextInt(CITIES.size()));
            if (!c.country().equals(home.country())
                    && GeoUtils.haversineKm(home.lat(), home.lon(), c.lat(), c.lon()) > 1_500) {
                return c;
            }
        }
    }

    /** Rejection-samples a timestamp whose local hour follows the diurnal curve. */
    private static long diurnalTime(SplittableRandom rnd, long startMillis, long spanMillis, int utcOffset) {
        while (true) {
            long t = startMillis + (long) (rnd.nextDouble() * spanMillis);
            int utcHour = Instant.ofEpochMilli(t).atOffset(ZoneOffset.UTC).getHour();
            int localHour = Math.floorMod(utcHour + utcOffset, 24);
            if (rnd.nextDouble() * DIURNAL_MAX <= DIURNAL[localHour]) {
                return t;
            }
        }
    }

    /** Moves a timestamp to between 00:00 and 04:59 local time on the same UTC day. */
    private static long atLocalNight(SplittableRandom rnd, long t, int utcOffset) {
        long dayStart = t - Math.floorMod(t, 86_400_000L);
        int localHour = rnd.nextInt(5);
        int utcHour = Math.floorMod(localHour - utcOffset, 24);
        return dayStart + utcHour * 3_600_000L + rnd.nextInt(3_600_000);
    }

    private static long between(SplittableRandom rnd, long from, long to) {
        return to <= from ? from : from + (long) (rnd.nextDouble() * (to - from));
    }

    private static double[] jitter(SplittableRandom rnd) {
        return new double[]{gaussian(rnd) * 0.04, gaussian(rnd) * 0.04};
    }

    private static double gaussian(SplittableRandom rnd) {
        double u1 = Math.max(1e-12, rnd.nextDouble());
        double u2 = rnd.nextDouble();
        return Math.sqrt(-2.0 * Math.log(u1)) * Math.cos(2 * Math.PI * u2);
    }

    private static <T> T pick(SplittableRandom rnd, List<T> items) {
        return items.get(rnd.nextInt(items.size()));
    }

    private static String randomIp(SplittableRandom rnd) {
        return (11 + rnd.nextInt(200)) + "." + rnd.nextInt(256) + "." + rnd.nextInt(256) + "." + rnd.nextInt(256);
    }

    private static String hex(SplittableRandom rnd, int length) {
        StringBuilder sb = new StringBuilder(length);
        for (int i = 0; i < length; i++) {
            sb.append(Character.forDigit(rnd.nextInt(16), 16));
        }
        return sb.toString();
    }

    private static String runTag(SplittableRandom rnd) {
        String alphabet = "0123456789ABCDEFGHJKMNPQRSTVWXYZ";
        StringBuilder sb = new StringBuilder(4);
        for (int i = 0; i < 4; i++) {
            sb.append(alphabet.charAt(rnd.nextInt(alphabet.length())));
        }
        return sb.toString();
    }

    private static double round6(double value) {
        return Math.round(value * 1_000_000.0) / 1_000_000.0;
    }
}

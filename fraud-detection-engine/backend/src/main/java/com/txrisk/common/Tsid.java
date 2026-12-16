package com.txrisk.common;

import java.util.concurrent.ThreadLocalRandom;

/**
 * Time-Sorted Unique Identifier generator (64-bit).
 *
 * <pre>
 *  | 42 bits: millis since 2024-01-01 | 10 bits: node id | 12 bits: counter |
 * </pre>
 *
 * IDs are assigned by the application before INSERT, which keeps Hibernate's JDBC batching
 * enabled on MySQL (IDENTITY generation would force one round-trip per row). They are
 * monotonic per node, so the primary-key B-tree is appended to rather than split randomly
 * the way random UUIDs would. Externally IDs travel as 13-character Crockford Base32 strings,
 * because JavaScript numbers cannot represent 64-bit integers exactly.
 */
public final class Tsid {

    static final long CUSTOM_EPOCH_MILLIS = 1_704_067_200_000L; // 2024-01-01T00:00:00Z
    private static final int NODE_BITS = 10;
    private static final int COUNTER_BITS = 12;
    private static final long COUNTER_MASK = (1L << COUNTER_BITS) - 1;
    private static final long MAX_NODE = (1L << NODE_BITS) - 1;
    private static final char[] ALPHABET = "0123456789ABCDEFGHJKMNPQRSTVWXYZ".toCharArray();
    private static final int[] DECODE = new int[128];

    static {
        java.util.Arrays.fill(DECODE, -1);
        for (int i = 0; i < ALPHABET.length; i++) {
            DECODE[ALPHABET[i]] = i;
            DECODE[Character.toLowerCase(ALPHABET[i])] = i;
        }
        // Crockford aliases
        DECODE['O'] = 0; DECODE['o'] = 0;
        DECODE['I'] = 1; DECODE['i'] = 1;
        DECODE['L'] = 1; DECODE['l'] = 1;
    }

    private final long nodeBits;
    private long lastMillis = -1L;
    private long counter;

    public Tsid(int nodeId) {
        if (nodeId < 0 || nodeId > MAX_NODE) {
            throw new IllegalArgumentException("nodeId must be in [0, " + MAX_NODE + "]");
        }
        this.nodeBits = ((long) nodeId) << COUNTER_BITS;
    }

    public synchronized long next() {
        long now = System.currentTimeMillis();
        if (now < lastMillis) {
            now = lastMillis; // clock moved backwards: stay on the last tick
        }
        if (now == lastMillis) {
            counter = (counter + 1) & COUNTER_MASK;
            if (counter == 0) {
                now = waitForNextMillis(lastMillis);
                counter = ThreadLocalRandom.current().nextLong(64);
            }
        } else {
            // start each millisecond at a small random offset to reduce cross-node collisions
            counter = ThreadLocalRandom.current().nextLong(64);
        }
        lastMillis = now;
        return ((now - CUSTOM_EPOCH_MILLIS) << (NODE_BITS + COUNTER_BITS)) | nodeBits | counter;
    }

    private static long waitForNextMillis(long last) {
        long now = System.currentTimeMillis();
        while (now <= last) {
            Thread.onSpinWait();
            now = System.currentTimeMillis();
        }
        return now;
    }

    /** Encodes a TSID as a fixed-width 13-character Crockford Base32 string. */
    public static String encode(long value) {
        char[] out = new char[13];
        out[0] = ALPHABET[(int) ((value >>> 60) & 0x0F)];
        for (int i = 1; i < 13; i++) {
            out[i] = ALPHABET[(int) ((value >>> (60 - i * 5)) & 0x1F)];
        }
        return new String(out);
    }

    /** Decodes a 13-character Crockford Base32 TSID string. */
    public static long decode(String text) {
        if (text == null || text.length() != 13) {
            throw new IllegalArgumentException("Invalid TSID: " + text);
        }
        long value = 0;
        for (int i = 0; i < 13; i++) {
            char c = text.charAt(i);
            int digit = c < 128 ? DECODE[c] : -1;
            if (digit < 0 || (i == 0 && digit > 0x0F)) {
                throw new IllegalArgumentException("Invalid TSID: " + text);
            }
            value = (value << (i == 0 ? 4 : 5)) | digit;
        }
        return value;
    }

    public static boolean isValid(String text) {
        try {
            decode(text);
            return true;
        } catch (IllegalArgumentException e) {
            return false;
        }
    }
}

package com.txrisk.common;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.HashSet;
import java.util.Set;

import org.junit.jupiter.api.Test;

class TsidTest {

    @Test
    void encodeDecodeRoundTrip() {
        Tsid tsid = new Tsid(7);
        for (int i = 0; i < 10_000; i++) {
            long id = tsid.next();
            String text = Tsid.encode(id);
            assertThat(text).hasSize(13);
            assertThat(Tsid.decode(text)).isEqualTo(id);
            assertThat(Tsid.decode(text.toLowerCase())).isEqualTo(id);
        }
        assertThat(Tsid.decode(Tsid.encode(Long.MAX_VALUE))).isEqualTo(Long.MAX_VALUE);
        assertThat(Tsid.decode(Tsid.encode(0L))).isZero();
    }

    @Test
    void idsAreUniqueAndMonotonic() {
        Tsid tsid = new Tsid(1);
        Set<Long> seen = new HashSet<>();
        long previous = -1;
        for (int i = 0; i < 200_000; i++) {
            long id = tsid.next();
            assertThat(id).isGreaterThan(previous);
            previous = id;
            seen.add(id);
        }
        assertThat(seen).hasSize(200_000);
    }

    @Test
    void rejectsInvalidInput() {
        assertThat(Tsid.isValid("ACC-0001")).isFalse();
        assertThat(Tsid.isValid("UUUUUUUUUUUUU")).isFalse(); // U is not in the Crockford alphabet
        assertThatThrownBy(() -> Tsid.decode(null)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new Tsid(5000)).isInstanceOf(IllegalArgumentException.class);
    }
}

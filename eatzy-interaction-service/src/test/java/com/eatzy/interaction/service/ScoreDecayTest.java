package com.eatzy.interaction.service;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

import java.time.Instant;

class ScoreDecayTest {
    private static int after(int score, String changed, String now) {
        return ScoreDecay.current(score, Instant.parse(changed), Instant.parse(now));
    }

    @Test
    void aFifthIsLostAtTheStartOfEveryMonth() {
        assertThat(after(100, "2026-12-01T00:00:00Z", "2026-12-31T23:59:59Z")).isEqualTo(100);
        assertThat(after(100, "2026-12-31T23:00:00Z", "2027-01-01T00:00:00Z")).isEqualTo(80);
        assertThat(after(100, "2026-12-31T23:00:00Z", "2027-03-05T00:00:00Z")).isEqualTo(51);
        assertThat(after(-50, "2026-12-31T23:00:00Z", "2027-01-05T00:00:00Z")).isEqualTo(-40);
        assertThat(after(1, "2026-12-31T23:00:00Z", "2027-01-05T00:00:00Z")).isZero();
    }

    @Test
    void anUnknownOrFutureDateLosesNothing() {
        assertThat(ScoreDecay.current(10, null, Instant.now())).isEqualTo(10);
        assertThat(after(10, "2027-02-01T00:00:00Z", "2026-12-31T00:00:00Z")).isEqualTo(10);
    }
}

package com.alonlerner.billing.platform.config;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Clock;
import java.time.Duration;
import java.time.ZoneOffset;
import org.junit.jupiter.api.Test;

class ClockConfigTest {

    @Test
    void clockRunsInUtc() {
        assertThat(new ClockConfig().clock().getZone()).isEqualTo(ZoneOffset.UTC);
    }

    /** Compares clocks, not instants: some machines' system clocks are no finer than microseconds anyway. */
    @Test
    void clockTicksInMicroseconds() {
        assertThat(new ClockConfig().clock())
                .isEqualTo(Clock.tick(Clock.systemUTC(), Duration.ofNanos(1_000)));
    }
}

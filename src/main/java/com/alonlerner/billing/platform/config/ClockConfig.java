package com.alonlerner.billing.platform.config;

import java.time.Clock;
import java.time.Duration;
import java.time.temporal.ChronoUnit;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** The application's source of time. Inject the Clock instead of calling Instant.now(). */
@Configuration(proxyBeanMethods = false)
public class ClockConfig {

    /** Ticks in microseconds, the precision of TIMESTAMPTZ, so a saved time reads back unchanged. */
    @Bean
    public Clock clock() {
        return Clock.tick(Clock.systemUTC(), Duration.of(1, ChronoUnit.MICROS));
    }
}

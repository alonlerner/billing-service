package com.alonlerner.billing.platform.id;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

class UuidV7IdGeneratorTest {

    private static final Instant NOW = Instant.parse("2026-01-31T10:15:30.123Z");

    private final UuidV7IdGenerator ids = new UuidV7IdGenerator(Clock.fixed(NOW, ZoneOffset.UTC));

    @Test
    void createsVersion7Uuids() {
        UUID id = ids.newId();

        assertThat(id.version()).isEqualTo(7);
        assertThat(id.variant()).isEqualTo(2);
    }

    @Test
    void takesTheTimestampFromTheClock() {
        // The first 48 bits of a UUIDv7 are the Unix time in milliseconds.
        assertThat(ids.newId().getMostSignificantBits() >>> 16).isEqualTo(NOW.toEpochMilli());
    }

    @Test
    void increasesWithinTheSameMillisecond() {
        List<String> generated = Stream.generate(() -> ids.newId().toString()).limit(10_000).toList();

        // Compared as text, which matches the unsigned byte order Postgres uses. UUID.compareTo is signed.
        assertThat(generated).isSorted().doesNotHaveDuplicates();
    }
}

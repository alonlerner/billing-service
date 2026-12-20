package com.alonlerner.billing.billing.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.alonlerner.billing.shared.DomainValidationException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;

class CancelTimingTest {

    @ParameterizedTest
    @EnumSource
    void readsEachTiming(CancelTiming timing) {
        assertThat(CancelTiming.of(timing.name())).isEqualTo(timing);
    }

    @Test
    void requiresAValue() {
        assertThatThrownBy(() -> CancelTiming.of(null))
                .isInstanceOfSatisfying(DomainValidationException.class,
                        e -> assertThat(e.code()).isEqualTo("subscription.cancel_when_required"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "now", "LATER"})
    void rejectsAnythingElse(String value) {
        assertThatThrownBy(() -> CancelTiming.of(value))
                .isInstanceOfSatisfying(DomainValidationException.class,
                        e -> assertThat(e.code()).isEqualTo("subscription.cancel_when_invalid"));
    }
}

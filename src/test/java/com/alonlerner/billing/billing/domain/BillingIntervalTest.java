package com.alonlerner.billing.billing.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.alonlerner.billing.shared.DomainValidationException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;

class BillingIntervalTest {

    @ParameterizedTest
    @EnumSource
    void readsEveryIntervalByName(BillingInterval interval) {
        assertThat(BillingInterval.of(interval.name())).isEqualTo(interval);
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "month", " MONTH", "WEEK"})
    void rejectsAnythingElse(String value) {
        assertThatThrownBy(() -> BillingInterval.of(value))
                .isInstanceOfSatisfying(DomainValidationException.class,
                        e -> assertThat(e.code()).isEqualTo("plan.interval_invalid"));
    }

    @Test
    void requiresAValue() {
        assertThatThrownBy(() -> BillingInterval.of(null))
                .isInstanceOfSatisfying(DomainValidationException.class,
                        e -> assertThat(e.code()).isEqualTo("plan.interval_required"));
    }
}

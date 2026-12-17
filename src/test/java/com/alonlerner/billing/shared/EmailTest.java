package com.alonlerner.billing.shared;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.Locale;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

class EmailTest {

    @Test
    void trimsAndLowercases() {
        assertThat(Email.of("  Dana.Cohen@Example.COM \n").value()).isEqualTo("dana.cohen@example.com");
    }

    @Test
    void spellingsOfOneAddressAreEqual() {
        assertThat(Email.of("A@Example.com")).isEqualTo(Email.of("a@example.com"));
    }

    @Test
    void lowercasingIgnoresTheDefaultLocale() {
        Locale original = Locale.getDefault();
        try {
            Locale.setDefault(Locale.forLanguageTag("tr-TR"));

            assertThat(Email.of("TITLE@X.COM").value()).isEqualTo("title@x.com");
        } finally {
            Locale.setDefault(original);
        }
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {"", "   "})
    void rejectsMissingValue(String raw) {
        assertRejected(() -> Email.of(raw), "email.required");
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "no-at-sign.com", "a@@b.com", "a@b@c.com", "@b.com", "a@", "a b@c.com", "a@b .com",
            "a b@c.com", "a@localhost", "a@.com", "a@com.",
            "a\0b@c.com", "a@b\0.com", "a\177b@c.com", "a\uD800b@c.com", "a@b\uDC00.com"})
    void rejectsMalformedAddresses(String raw) {
        assertRejected(() -> Email.of(raw), "email.invalid");
    }

    @Test
    void limitsLengthTo254() {
        String domain = "@example.com";
        String longest = "a".repeat(254 - domain.length()) + domain;

        assertThat(Email.of(longest).value()).hasSize(254);
        assertRejected(() -> Email.of("a" + longest), "email.too_long");
    }

    private static void assertRejected(ThrowingCallable call, String code) {
        assertThatThrownBy(call)
                .isInstanceOfSatisfying(DomainValidationException.class,
                        e -> assertThat(e.code()).isEqualTo(code));
    }
}

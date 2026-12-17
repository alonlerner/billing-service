package com.alonlerner.billing.billing.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.alonlerner.billing.shared.CustomerId;
import com.alonlerner.billing.shared.DomainValidationException;
import com.alonlerner.billing.shared.Email;
import com.alonlerner.billing.shared.FakeIdGenerator;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

class CustomerTest {

    private static final Instant NOW = Instant.parse("2026-01-31T10:15:30Z");
    private static final Email EMAIL = Email.of("dana@example.com");

    private final FakeIdGenerator ids = new FakeIdGenerator();
    private final Clock clock = Clock.fixed(NOW, ZoneOffset.UTC);

    @Test
    void createsACustomer() {
        Customer customer = Customer.create(ids, clock, "  Dana Cohen ", EMAIL);

        assertThat(customer.id()).isEqualTo(new CustomerId(new FakeIdGenerator().newId()));
        assertThat(customer.name()).isEqualTo("Dana Cohen");
        assertThat(customer.email()).isEqualTo(EMAIL);
        assertThat(customer.createdAt()).isEqualTo(NOW);
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {"", "   "})
    void rejectsMissingName(String name) {
        assertRejected(() -> Customer.create(ids, clock, name, EMAIL), "customer.name_required");
    }

    @ParameterizedTest
    @ValueSource(strings = {"\0", "Da\0na", "Da\nna", "Da\177na", "Da\uD800na", "Da\uDC00na", "\uDC00\uD800"})
    void rejectsCharactersThatCannotBeStored(String name) {
        assertRejected(() -> Customer.create(ids, clock, name, EMAIL), "customer.name_invalid");
    }

    @Test
    void limitsNameTo200CodePoints() {
        String longest = "😀".repeat(200);

        assertThat(Customer.create(ids, clock, longest, EMAIL).name()).isEqualTo(longest);
        assertRejected(() -> Customer.create(ids, clock, longest + "a", EMAIL), "customer.name_too_long");
    }

    @Test
    void rejectsMissingEmail() {
        assertRejected(() -> Customer.create(ids, clock, "Dana", null), "customer.email_required");
    }

    @Test
    void rejectsMissingId() {
        assertRejected(() -> new CustomerId(null), "customer.id_required");
    }

    @Test
    void restoresAStoredCustomerAsGiven() {
        CustomerId id = new CustomerId(ids.newId());

        Customer customer = Customer.restore(id, "Dana Cohen", EMAIL, NOW);

        assertThat(customer.id()).isEqualTo(id);
        assertThat(customer.name()).isEqualTo("Dana Cohen");
        assertThat(customer.email()).isEqualTo(EMAIL);
        assertThat(customer.createdAt()).isEqualTo(NOW);
    }

    @Test
    void isIdentifiedByItsId() {
        Customer first = Customer.create(ids, clock, "Dana", EMAIL);
        Customer second = Customer.create(ids, clock, "Dana", EMAIL);

        assertThat(first).isEqualTo(first).isNotEqualTo(second);
    }

    private static void assertRejected(ThrowingCallable call, String code) {
        assertThatThrownBy(call)
                .isInstanceOfSatisfying(DomainValidationException.class,
                        e -> assertThat(e.code()).isEqualTo(code));
    }
}

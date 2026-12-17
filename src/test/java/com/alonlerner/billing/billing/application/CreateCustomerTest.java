package com.alonlerner.billing.billing.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.alonlerner.billing.billing.domain.Customer;
import com.alonlerner.billing.shared.DomainException;
import com.alonlerner.billing.shared.FakeIdGenerator;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.Test;

class CreateCustomerTest {

    private static final Instant NOW = Instant.parse("2026-01-31T10:15:30Z");

    private final InMemoryCustomerRepository customers = new InMemoryCustomerRepository();
    private final CreateCustomer createCustomer =
            new CreateCustomer(customers, new FakeIdGenerator(), Clock.fixed(NOW, ZoneOffset.UTC));

    @Test
    void savesTheNewCustomer() {
        Customer customer = createCustomer.create("Dana Cohen", "  Dana@Example.com ");

        assertThat(customer.email().value()).isEqualTo("dana@example.com");
        assertThat(customer.createdAt()).isEqualTo(NOW);
        assertThat(customers.findById(customer.id())).contains(customer);
    }

    @Test
    void rejectsATakenEmailInAnyCasing() {
        createCustomer.create("Dana Cohen", "dana@example.com");

        assertRejected(() -> createCustomer.create("Dana Levi", "DANA@example.com"), "customer.email_taken");
    }

    @Test
    void savesNothingWhenTheInputIsInvalid() {
        assertRejected(() -> createCustomer.create(" ", "dana@example.com"), "customer.name_required");
        assertRejected(() -> createCustomer.create("Dana Cohen", "not-an-email"), "email.invalid");
        assertRejected(() -> createCustomer.create("Dana Cohen", null), "email.required");

        // The email of the rejected requests is still free.
        assertThat(createCustomer.create("Dana Cohen", "dana@example.com")).isNotNull();
    }

    private static void assertRejected(ThrowingCallable call, String code) {
        assertThatThrownBy(call)
                .isInstanceOfSatisfying(DomainException.class, e -> assertThat(e.code()).isEqualTo(code));
    }
}

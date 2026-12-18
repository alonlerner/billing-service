package com.alonlerner.billing.billing.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.alonlerner.billing.billing.domain.Customer;
import com.alonlerner.billing.payments.PaymentMethodDetails;
import com.alonlerner.billing.payments.PaymentMethodId;
import com.alonlerner.billing.payments.PaymentsApi;
import com.alonlerner.billing.shared.CustomerId;
import com.alonlerner.billing.shared.Email;
import com.alonlerner.billing.shared.FakeIdGenerator;
import com.alonlerner.billing.shared.NotFoundException;
import java.time.Clock;
import java.time.Instant;
import java.time.YearMonth;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

class AddPaymentMethodTest {

    private final FakeIdGenerator ids = new FakeIdGenerator();
    private final InMemoryCustomerRepository customers = new InMemoryCustomerRepository();
    private final List<CustomerId> askedFor = new ArrayList<>();
    private final PaymentMethodDetails details =
            new PaymentMethodDetails(new PaymentMethodId(ids.newId()), "VISA", "4242", YearMonth.of(2029, 12));
    private final PaymentsApi payments = (customerId, token) -> {
        askedFor.add(customerId);
        return details;
    };
    private final AddPaymentMethod useCase = new AddPaymentMethod(new CustomerQueries(customers), payments);

    @Test
    void addsACardForAnExistingCustomer() {
        Customer customer = Customer.create(ids, Clock.fixed(Instant.EPOCH, ZoneOffset.UTC), "Dana",
                Email.of("dana@example.com"));
        customers.add(customer);

        assertThat(useCase.add(customer.id(), "tok_visa")).isEqualTo(details);
        assertThat(askedFor).containsExactly(customer.id());
    }

    @Test
    void doesNotReachPaymentsForAnUnknownCustomer() {
        assertThatThrownBy(() -> useCase.add(new CustomerId(ids.newId()), "tok_visa"))
                .isInstanceOfSatisfying(NotFoundException.class,
                        e -> assertThat(e.code()).isEqualTo("customer.not_found"));
        assertThat(askedFor).isEmpty();
    }
}

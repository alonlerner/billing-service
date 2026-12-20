package com.alonlerner.billing.billing.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.alonlerner.billing.billing.domain.Customer;
import com.alonlerner.billing.payments.ChargeResult;
import com.alonlerner.billing.payments.PaymentAttemptDetails;
import com.alonlerner.billing.payments.PaymentMethodDetails;
import com.alonlerner.billing.payments.PaymentMethodId;
import com.alonlerner.billing.payments.PaymentsApi;
import com.alonlerner.billing.shared.CustomerId;
import com.alonlerner.billing.shared.Email;
import com.alonlerner.billing.shared.FakeIdGenerator;
import com.alonlerner.billing.shared.InvoiceId;
import com.alonlerner.billing.shared.Money;
import com.alonlerner.billing.shared.NotFoundException;
import java.time.Clock;
import java.time.Instant;
import java.time.YearMonth;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class AddPaymentMethodTest {

    private final FakeIdGenerator ids = new FakeIdGenerator();
    private final InMemoryCustomerRepository customers = new InMemoryCustomerRepository();
    private final List<CustomerId> askedFor = new ArrayList<>();
    private final PaymentMethodDetails details =
            new PaymentMethodDetails(new PaymentMethodId(ids.newId()), "VISA", "4242", YearMonth.of(2029, 12));
    private final PaymentsApi payments = new PaymentsApi() {
        @Override
        public PaymentMethodDetails addPaymentMethod(CustomerId customerId, String token) {
            askedFor.add(customerId);
            return details;
        }

        @Override
        public Optional<PaymentMethodDetails> findPaymentMethod(CustomerId customerId,
                PaymentMethodId paymentMethodId) {
            throw new AssertionError("Adding a card must not look one up");
        }

        @Override
        public List<PaymentAttemptDetails> attemptsFor(InvoiceId invoiceId) {
            throw new AssertionError("Adding a card must not read attempts");
        }

        @Override
        public ChargeResult charge(InvoiceId invoiceId, CustomerId customerId, PaymentMethodId paymentMethodId,
                Money amount) {
            throw new AssertionError("Adding a card must not charge it");
        }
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

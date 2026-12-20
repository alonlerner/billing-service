package com.alonlerner.billing.billing.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.alonlerner.billing.billing.domain.BillingInterval;
import com.alonlerner.billing.billing.domain.BillingPeriod;
import com.alonlerner.billing.billing.domain.Customer;
import com.alonlerner.billing.billing.domain.Invoice;
import com.alonlerner.billing.billing.domain.Plan;
import com.alonlerner.billing.billing.domain.Subscription;
import com.alonlerner.billing.payments.PaymentAttemptDetails;
import com.alonlerner.billing.payments.PaymentMethodId;
import com.alonlerner.billing.shared.CursorPage;
import com.alonlerner.billing.shared.CustomerId;
import com.alonlerner.billing.shared.DomainValidationException;
import com.alonlerner.billing.shared.Email;
import com.alonlerner.billing.shared.FakeIdGenerator;
import com.alonlerner.billing.shared.InvoiceId;
import com.alonlerner.billing.shared.Money;
import com.alonlerner.billing.shared.NotFoundException;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class InvoiceQueriesTest {

    private static final Instant NOW = Instant.parse("2027-01-31T10:15:30Z");

    private final FakeIdGenerator ids = new FakeIdGenerator();
    private final Clock clock = Clock.fixed(NOW, ZoneOffset.UTC);
    private final InMemoryCustomerRepository customers = new InMemoryCustomerRepository();
    private final InMemoryInvoiceRepository invoices = new InMemoryInvoiceRepository();
    private final FakePaymentsApi payments = new FakePaymentsApi();
    private final InvoiceQueries queries =
            new InvoiceQueries(invoices, new CustomerQueries(customers), payments);

    private final Customer customer = Customer.create(ids, clock, "Dana", Email.of("dana@example.com"));
    private final Plan plan = Plan.create(ids, clock, "Pro", Money.of("12", "USD"), BillingInterval.MONTH);
    private final Subscription subscription =
            Subscription.create(ids, clock, customer.id(), plan, new PaymentMethodId(ids.newId()));

    InvoiceQueriesTest() {
        customers.add(customer);
    }

    @Test
    void showsAnInvoiceWithItsPaymentAttempts() {
        Invoice invoice = addInvoice(1);
        PaymentAttemptDetails attempt = new PaymentAttemptDetails(FakePaymentsApi.ATTEMPT, 1,
                PaymentAttemptDetails.Status.SUCCEEDED, invoice.total(), null, null, subscription.paymentMethodId(),
                NOW, NOW);
        payments.attempts.put(invoice.id(), List.of(attempt));

        InvoiceQueries.InvoiceDetail detail = queries.detail(invoice.id());

        assertThat(detail.invoice()).isEqualTo(invoice);
        assertThat(detail.attempts()).containsExactly(attempt);
    }

    @Test
    void reportsAnUnknownInvoice() {
        assertThatThrownBy(() -> queries.detail(new InvoiceId(ids.newId())))
                .isInstanceOfSatisfying(NotFoundException.class,
                        e -> assertThat(e.code()).isEqualTo("invoice.not_found"));
    }

    @Test
    void listsACustomersInvoicesNewestFirst() {
        Invoice first = addInvoice(1);
        Invoice second = addInvoice(2);
        Invoice third = addInvoice(3);

        CursorPage<Invoice> page = queries.listForCustomer(customer.id(), null, 2);

        assertThat(page.items()).containsExactly(third, second);
        assertThat(page.hasMore()).isTrue();
        assertThat(queries.listForCustomer(customer.id(), second.id(), 2).items()).containsExactly(first);
    }

    @Test
    void reportsAnUnknownCustomerInsteadOfAnEmptyList() {
        assertThatThrownBy(() -> queries.listForCustomer(new CustomerId(ids.newId()), null, 20))
                .isInstanceOfSatisfying(NotFoundException.class,
                        e -> assertThat(e.code()).isEqualTo("customer.not_found"));
    }

    @ParameterizedTest
    @ValueSource(ints = {0, -1, 101})
    void rejectsABadPageSize(int limit) {
        assertThatThrownBy(() -> queries.listForCustomer(customer.id(), null, limit))
                .isInstanceOfSatisfying(DomainValidationException.class,
                        e -> assertThat(e.code()).isEqualTo("page.invalid_limit"));
    }

    private Invoice addInvoice(int number) {
        Invoice invoice = Invoice.forPeriod(ids, clock, number, subscription, plan,
                BillingPeriod.of(NOW, BillingInterval.MONTH, number));
        invoices.add(invoice);
        return invoice;
    }
}

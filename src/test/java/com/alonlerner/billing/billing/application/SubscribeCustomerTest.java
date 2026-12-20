package com.alonlerner.billing.billing.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.alonlerner.billing.billing.domain.BillingInterval;
import com.alonlerner.billing.billing.domain.Customer;
import com.alonlerner.billing.billing.domain.Invoice;
import com.alonlerner.billing.billing.domain.InvoiceStatus;
import com.alonlerner.billing.billing.domain.Plan;
import com.alonlerner.billing.billing.domain.PlanId;
import com.alonlerner.billing.billing.domain.Subscription;
import com.alonlerner.billing.billing.domain.SubscriptionStatus;
import com.alonlerner.billing.payments.ChargeResult;
import com.alonlerner.billing.payments.PaymentMethodId;
import com.alonlerner.billing.shared.CustomerId;
import com.alonlerner.billing.shared.DomainException;
import com.alonlerner.billing.shared.DomainValidationException;
import com.alonlerner.billing.shared.DuplicateException;
import com.alonlerner.billing.shared.Email;
import com.alonlerner.billing.shared.FakeIdGenerator;
import com.alonlerner.billing.shared.InvalidStateTransitionException;
import com.alonlerner.billing.shared.Money;
import com.alonlerner.billing.shared.NotFoundException;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.support.TransactionOperations;

class SubscribeCustomerTest {

    private final FakeIdGenerator ids = new FakeIdGenerator();
    private final Clock clock = Clock.fixed(Instant.parse("2027-01-31T10:15:30Z"), ZoneOffset.UTC);
    private final InMemoryCustomerRepository customers = new InMemoryCustomerRepository();
    private final InMemoryPlanRepository plans = new InMemoryPlanRepository();
    private final InMemorySubscriptionRepository subscriptions = new InMemorySubscriptionRepository();
    private final InMemoryInvoiceRepository invoices = new InMemoryInvoiceRepository();
    private final FakePaymentsApi payments = new FakePaymentsApi();
    private final SubscribeCustomer useCase = new SubscribeCustomer(new CustomerQueries(customers),
            new PlanQueries(plans), payments, subscriptions, invoices, invoices, ids, clock,
            TransactionOperations.withoutTransaction());

    private final Customer customer = Customer.create(ids, clock, "Dana", Email.of("dana@example.com"));
    private final Plan pro = plan("Pro", "12.00");
    private final PaymentMethodId card = new PaymentMethodId(ids.newId());

    SubscribeCustomerTest() {
        customers.add(customer);
        plans.add(pro);
        payments.addCard(customer.id(), card);
    }

    @Test
    void savesAnIncompleteSubscriptionAndAnOpenInvoiceBeforeCharging() {
        payments.answer = () -> {
            assertThat(onlySubscription().status()).isEqualTo(SubscriptionStatus.INCOMPLETE);
            assertThat(onlyInvoice().status()).isEqualTo(InvoiceStatus.OPEN);
            return result(ChargeResult.Status.SUCCEEDED, null, false);
        };

        subscribe();

        assertThat(payments.charges).containsExactly(
                new FakePaymentsApi.Charge(onlyInvoice().id(), customer.id(), card, Money.of("12.00", "USD")));
    }

    @Test
    void activatesAndPaysWhenTheChargeSucceeds() {
        Subscription result = subscribe();

        assertThat(result.status()).isEqualTo(SubscriptionStatus.ACTIVE);
        assertThat(onlySubscription().status()).isEqualTo(SubscriptionStatus.ACTIVE);
        assertThat(onlyInvoice().status()).isEqualTo(InvoiceStatus.PAID);
        assertThat(onlyInvoice().number()).isEqualTo(1);
        assertThat(onlyInvoice().period()).isEqualTo(result.currentPeriod());
    }

    @Test
    void expiresAndVoidsOnADeclineAndSaysWhy() {
        payments.answer = () -> result(ChargeResult.Status.FAILED, "insufficient_funds", true);

        assertThatThrownBy(this::subscribe).isInstanceOfSatisfying(DomainValidationException.class, e -> {
            assertThat(e.code()).isEqualTo("payment.declined");
            assertThat(e.details()).isEqualTo(Map.of("declineCode", "insufficient_funds", "retryable", true,
                    "subscriptionId", onlySubscription().id().value()));
        });
        assertThat(onlySubscription().status()).isEqualTo(SubscriptionStatus.INCOMPLETE_EXPIRED);
        assertThat(onlyInvoice().status()).isEqualTo(InvoiceStatus.VOID);
    }

    @Test
    void canSubscribeAgainAfterADecline() {
        payments.answer = () -> result(ChargeResult.Status.FAILED, "card_declined", false);
        assertThatThrownBy(this::subscribe).isInstanceOf(DomainValidationException.class);
        payments.answer = () -> result(ChargeResult.Status.SUCCEEDED, null, false);

        assertThat(subscribe().status()).isEqualTo(SubscriptionStatus.ACTIVE);
    }

    @Test
    void staysIncompleteWhenTheOutcomeIsUnknown() {
        payments.answer = () -> result(ChargeResult.Status.UNKNOWN, null, false);

        Subscription result = subscribe();

        assertThat(result.status()).isEqualTo(SubscriptionStatus.INCOMPLETE);
        assertThat(onlySubscription().status()).isEqualTo(SubscriptionStatus.INCOMPLETE);
        assertThat(onlyInvoice().status()).isEqualTo(InvoiceStatus.OPEN);
    }

    @Test
    void paysAFreePeriodWithoutCharging() {
        Plan free = plan("Free", "0");
        plans.add(free);

        Subscription result = useCase.subscribe(customer.id(), free.id(), card);

        assertThat(result.status()).isEqualTo(SubscriptionStatus.ACTIVE);
        assertThat(onlySubscription().status()).isEqualTo(SubscriptionStatus.ACTIVE);
        assertThat(onlyInvoice().status()).isEqualTo(InvoiceStatus.PAID);
        assertThat(payments.charges).isEmpty();
    }

    @Test
    void refusesAnUnknownCustomerPlanOrCard() {
        assertRefused(() -> useCase.subscribe(new CustomerId(ids.newId()), pro.id(), card),
                NotFoundException.class, "customer.not_found");
        assertRefused(() -> useCase.subscribe(customer.id(), new PlanId(ids.newId()), card),
                NotFoundException.class, "plan.not_found");
        assertRefused(() -> useCase.subscribe(customer.id(), pro.id(), new PaymentMethodId(ids.newId())),
                NotFoundException.class, "payment_method.not_found");
    }

    @Test
    void refusesAnotherCustomersCard() {
        PaymentMethodId theirs = new PaymentMethodId(ids.newId());
        payments.addCard(new CustomerId(ids.newId()), theirs);

        assertRefused(() -> useCase.subscribe(customer.id(), pro.id(), theirs),
                NotFoundException.class, "payment_method.not_found");
    }

    @Test
    void refusesAnArchivedPlan() {
        pro.archive();
        plans.update(pro);

        assertRefused(this::subscribe, InvalidStateTransitionException.class, "subscription.plan_archived");
    }

    @Test
    void refusesASecondLiveSubscriptionWithoutCharging() {
        subscribe();

        assertThatThrownBy(this::subscribe).isInstanceOfSatisfying(DuplicateException.class,
                e -> assertThat(e.code()).isEqualTo("subscription.already_live"));
        assertThat(payments.charges).hasSize(1);
        assertThat(invoices.all()).hasSize(1);
    }

    @Test
    void expiresAndVoidsWhenPaymentsRefusesBeforeCharging() {
        payments.answer = () -> {
            throw new NotFoundException("payment_method.not_found", "Payment method not found");
        };

        assertThatThrownBy(this::subscribe).isInstanceOf(NotFoundException.class);

        assertThat(onlySubscription().status()).isEqualTo(SubscriptionStatus.INCOMPLETE_EXPIRED);
        assertThat(onlyInvoice().status()).isEqualTo(InvoiceStatus.VOID);
    }

    @Test
    void staysIncompleteWhenChargingFailsUnexpectedly() {
        payments.answer = () -> {
            throw new IllegalStateException("The database is down");
        };

        assertThatThrownBy(this::subscribe).isInstanceOf(IllegalStateException.class);

        assertThat(onlySubscription().status()).isEqualTo(SubscriptionStatus.INCOMPLETE);
        assertThat(onlyInvoice().status()).isEqualTo(InvoiceStatus.OPEN);
    }

    @Test
    void staysIncompleteWhenTheOutcomeCannotBeSaved() {
        invoices.failUpdates = true;

        assertThatThrownBy(this::subscribe).isInstanceOf(IllegalStateException.class);

        assertThat(onlySubscription().status()).isEqualTo(SubscriptionStatus.INCOMPLETE);
        assertThat(onlyInvoice().status()).isEqualTo(InvoiceStatus.OPEN);
    }

    private Subscription subscribe() {
        return useCase.subscribe(customer.id(), pro.id(), card);
    }

    private Plan plan(String name, String price) {
        return Plan.create(ids, clock, name, Money.of(price, "USD"), BillingInterval.MONTH);
    }

    private Subscription onlySubscription() {
        assertThat(subscriptions.all()).hasSize(1);
        return subscriptions.all().getFirst();
    }

    private Invoice onlyInvoice() {
        assertThat(invoices.all()).hasSize(1);
        return invoices.all().getFirst();
    }

    private static ChargeResult result(ChargeResult.Status status, String declineCode, boolean retryable) {
        return new ChargeResult(FakePaymentsApi.ATTEMPT, status, declineCode, retryable);
    }

    private void assertRefused(Runnable action, Class<? extends DomainException> type, String code) {
        assertThatThrownBy(action::run)
                .isInstanceOfSatisfying(type, e -> assertThat(e.code()).isEqualTo(code));
        assertThat(subscriptions.all()).isEmpty();
        assertThat(invoices.all()).isEmpty();
        assertThat(payments.charges).isEmpty();
    }
}

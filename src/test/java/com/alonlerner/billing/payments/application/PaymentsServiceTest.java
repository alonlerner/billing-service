package com.alonlerner.billing.payments.application;

import static org.assertj.core.api.Assertions.assertThat;

import com.alonlerner.billing.payments.PaymentAttemptDetails;
import com.alonlerner.billing.payments.PaymentMethodId;
import com.alonlerner.billing.payments.domain.CardBrand;
import com.alonlerner.billing.payments.domain.PaymentAttempt;
import com.alonlerner.billing.payments.domain.PaymentMethod;
import com.alonlerner.billing.shared.CustomerId;
import com.alonlerner.billing.shared.FakeIdGenerator;
import com.alonlerner.billing.shared.InvoiceId;
import com.alonlerner.billing.shared.Money;
import java.time.Clock;
import java.time.Instant;
import java.time.YearMonth;
import java.time.ZoneOffset;
import org.junit.jupiter.api.Test;

/** The read side of the payments API. Adding and charging cards are tested with their use cases. */
class PaymentsServiceTest {

    private static final Instant NOW = Instant.parse("2026-12-20T10:00:00Z");

    private final FakeIdGenerator ids = new FakeIdGenerator();
    private final Clock clock = Clock.fixed(NOW, ZoneOffset.UTC);
    private final InMemoryPaymentMethodRepository paymentMethods = new InMemoryPaymentMethodRepository();
    private final InMemoryPaymentAttemptRepository attempts = new InMemoryPaymentAttemptRepository();
    private final PaymentsService payments = new PaymentsService(null, null, paymentMethods, attempts);

    private final InvoiceId invoice = new InvoiceId(ids.newId());
    private final PaymentMethodId card = new PaymentMethodId(ids.newId());
    private final Money amount = Money.of("12.00", "USD");

    @Test
    void reportsTheAttemptsOfAnInvoiceInOrder() {
        PaymentAttempt declined = attempt(1);
        attempts.add(declined);
        declined.fail(clock, "insufficient_funds", true);
        attempts.update(declined);
        PaymentAttempt pending = attempt(2);
        attempts.add(pending);

        assertThat(payments.attemptsFor(invoice)).containsExactly(
                new PaymentAttemptDetails(declined.id(), 1, PaymentAttemptDetails.Status.FAILED, amount,
                        "insufficient_funds", true, card, NOW, NOW),
                new PaymentAttemptDetails(pending.id(), 2, PaymentAttemptDetails.Status.PENDING, amount, null, null,
                        card, NOW, null));
    }

    @Test
    void reportsNoAttemptsForAnInvoiceWithoutAny() {
        assertThat(payments.attemptsFor(invoice)).isEmpty();
    }

    @Test
    void findsACardOnlyForItsOwner() {
        CustomerId owner = new CustomerId(ids.newId());
        PaymentMethod method = PaymentMethod.create(ids, clock, owner, "pm_1", CardBrand.VISA, "4242",
                YearMonth.of(2029, 12));
        paymentMethods.add(method);

        assertThat(payments.findPaymentMethod(owner, method.id()))
                .hasValueSatisfying(found -> assertThat(found.last4()).isEqualTo("4242"));
        assertThat(payments.findPaymentMethod(new CustomerId(ids.newId()), method.id())).isEmpty();
    }

    private PaymentAttempt attempt(int number) {
        return PaymentAttempt.create(ids, clock, invoice, card, amount, number);
    }
}

package com.alonlerner.billing.payments.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.alonlerner.billing.MutableClock;
import com.alonlerner.billing.payments.PaymentMethodId;
import com.alonlerner.billing.shared.DomainException;
import com.alonlerner.billing.shared.DomainValidationException;
import com.alonlerner.billing.shared.FakeIdGenerator;
import com.alonlerner.billing.shared.InvalidStateTransitionException;
import com.alonlerner.billing.shared.InvoiceId;
import com.alonlerner.billing.shared.Money;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

class PaymentAttemptTest {

    private static final Instant CREATED = Instant.parse("2027-01-31T10:15:30Z");
    private static final Instant LATER = CREATED.plusSeconds(5);

    private final FakeIdGenerator ids = new FakeIdGenerator();
    private final MutableClock clock = new MutableClock(CREATED);
    private final InvoiceId invoiceId = new InvoiceId(UUID.fromString("00000000-0000-7000-8000-0000000000e1"));
    private final PaymentMethodId cardId =
            new PaymentMethodId(UUID.fromString("00000000-0000-7000-8000-0000000000a1"));
    private final Money amount = Money.of("12.00", "USD");

    @Test
    void startsPendingWithNoOutcome() {
        PaymentAttempt attempt = newAttempt();

        assertThat(attempt.id()).isNotNull();
        assertThat(attempt.invoiceId()).isEqualTo(invoiceId);
        assertThat(attempt.paymentMethodId()).isEqualTo(cardId);
        assertThat(attempt.amount()).isEqualTo(amount);
        assertThat(attempt.attemptNumber()).isEqualTo(1);
        assertThat(attempt.status()).isEqualTo(PaymentAttemptStatus.PENDING);
        assertThat(attempt.createdAt()).isEqualTo(CREATED);
        assertThat(attempt.completedAt()).isNull();
        assertThat(attempt.providerReference()).isNull();
        assertThat(attempt.declineCode()).isNull();
        assertThat(attempt.retryable()).isNull();
    }

    @Test
    void usesItsIdAsTheIdempotencyKey() {
        PaymentAttempt attempt = newAttempt();

        assertThat(attempt.idempotencyKey()).isEqualTo(attempt.id().value().toString());
        assertThat(newAttempt().idempotencyKey()).isNotEqualTo(attempt.idempotencyKey());
    }

    @Test
    void succeedsWithTheProvidersReference() {
        PaymentAttempt attempt = newAttempt();
        clock.set(LATER);

        attempt.succeed(clock, "ch_1");

        assertThat(attempt.status()).isEqualTo(PaymentAttemptStatus.SUCCEEDED);
        assertThat(attempt.providerReference()).isEqualTo("ch_1");
        assertThat(attempt.completedAt()).isEqualTo(LATER);
        assertThat(attempt.declineCode()).isNull();
        assertThat(attempt.retryable()).isNull();
    }

    @Test
    void failsWithADeclineCode() {
        PaymentAttempt attempt = newAttempt();
        clock.set(LATER);

        attempt.fail(clock, "insufficient_funds", true);

        assertThat(attempt.status()).isEqualTo(PaymentAttemptStatus.FAILED);
        assertThat(attempt.declineCode()).isEqualTo("insufficient_funds");
        assertThat(attempt.retryable()).isTrue();
        assertThat(attempt.completedAt()).isEqualTo(LATER);
        assertThat(attempt.providerReference()).isNull();
    }

    @Test
    void canBeMarkedUnknown() {
        PaymentAttempt attempt = newAttempt();
        clock.set(LATER);

        attempt.markUnknown(clock);

        assertThat(attempt.status()).isEqualTo(PaymentAttemptStatus.UNKNOWN);
        assertThat(attempt.completedAt()).isEqualTo(LATER);
        assertThat(attempt.providerReference()).isNull();
        assertThat(attempt.declineCode()).isNull();
    }

    @ParameterizedTest
    @EnumSource(mode = EnumSource.Mode.EXCLUDE, names = "PENDING")
    void onlyAPendingAttemptGetsAnOutcome(PaymentAttemptStatus status) {
        PaymentAttempt attempt = newAttempt();
        switch (status) {
            case SUCCEEDED -> attempt.succeed(clock, "ch_1");
            case FAILED -> attempt.fail(clock, "card_declined", false);
            case UNKNOWN -> attempt.markUnknown(clock);
            case PENDING -> { }
        }

        assertRejected(() -> attempt.succeed(clock, "ch_2"),
                InvalidStateTransitionException.class, "payment.attempt_not_pending");
        assertRejected(() -> attempt.fail(clock, "card_declined", false),
                InvalidStateTransitionException.class, "payment.attempt_not_pending");
        assertRejected(() -> attempt.markUnknown(clock),
                InvalidStateTransitionException.class, "payment.attempt_not_pending");
        assertThat(attempt.status()).isEqualTo(status);
    }

    @Test
    void rejectsABlankReferenceOrDeclineCodeAndStaysPending() {
        PaymentAttempt attempt = newAttempt();

        assertRejected(() -> attempt.succeed(clock, " "),
                DomainValidationException.class, "payment.provider_reference_required");
        assertRejected(() -> attempt.fail(clock, null, true),
                DomainValidationException.class, "payment.decline_code_required");
        assertThat(attempt.status()).isEqualTo(PaymentAttemptStatus.PENDING);
    }

    @Test
    void rejectsAnOverlongReferenceOrDeclineCodeAndStaysPending() {
        PaymentAttempt attempt = newAttempt();

        assertRejected(() -> attempt.succeed(clock, "r".repeat(256)),
                DomainValidationException.class, "payment.provider_reference_too_long");
        assertRejected(() -> attempt.fail(clock, "c".repeat(51), true),
                DomainValidationException.class, "payment.decline_code_too_long");
        assertThat(attempt.status()).isEqualTo(PaymentAttemptStatus.PENDING);
    }

    @Test
    void acceptsAReferenceAndADeclineCodeAtTheLimit() {
        PaymentAttempt paid = newAttempt();
        PaymentAttempt declined = newAttempt();

        paid.succeed(clock, "r".repeat(255));
        declined.fail(clock, "c".repeat(50), true);

        assertThat(paid.providerReference()).hasSize(255);
        assertThat(declined.declineCode()).hasSize(50);
    }

    @Test
    void rejectsAChargeOfZeroOrLess() {
        assertRejected(() -> attemptFor(Money.of("0", "USD")),
                DomainValidationException.class, "payment.amount_not_positive");
        assertRejected(() -> attemptFor(Money.of("-1", "USD")),
                DomainValidationException.class, "payment.amount_not_positive");
    }

    @Test
    void requiresAnInvoiceACardAnAmountAndAPositiveNumber() {
        assertRejected(() -> PaymentAttempt.create(ids, clock, null, cardId, amount, 1),
                DomainValidationException.class, "payment.invoice_required");
        assertRejected(() -> PaymentAttempt.create(ids, clock, invoiceId, null, amount, 1),
                DomainValidationException.class, "payment.payment_method_required");
        assertRejected(() -> attemptFor(null), DomainValidationException.class, "payment.amount_required");
        assertRejected(() -> PaymentAttempt.create(ids, clock, invoiceId, cardId, amount, 0),
                DomainValidationException.class, "payment.attempt_number_invalid");
    }

    private PaymentAttempt newAttempt() {
        return attemptFor(amount);
    }

    private PaymentAttempt attemptFor(Money charge) {
        return PaymentAttempt.create(ids, clock, invoiceId, cardId, charge, 1);
    }

    private static void assertRejected(Runnable action, Class<? extends DomainException> type, String code) {
        assertThatThrownBy(action::run)
                .isInstanceOfSatisfying(type, e -> assertThat(e.code()).isEqualTo(code));
    }
}

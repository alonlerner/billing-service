package com.alonlerner.billing.payments.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.alonlerner.billing.payments.ChargeResult;
import com.alonlerner.billing.payments.PaymentMethodId;
import com.alonlerner.billing.payments.domain.CardBrand;
import com.alonlerner.billing.payments.domain.PaymentAttempt;
import com.alonlerner.billing.payments.domain.PaymentAttemptStatus;
import com.alonlerner.billing.payments.domain.PaymentMethod;
import com.alonlerner.billing.payments.port.AttachedCard;
import com.alonlerner.billing.payments.port.ChargeOutcome;
import com.alonlerner.billing.payments.port.PaymentProvider;
import com.alonlerner.billing.payments.port.ProviderTimeoutException;
import com.alonlerner.billing.shared.CustomerId;
import com.alonlerner.billing.shared.DomainException;
import com.alonlerner.billing.shared.DomainValidationException;
import com.alonlerner.billing.shared.DuplicateException;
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
import java.util.UUID;
import java.util.function.Supplier;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

class ChargeCardTest {

    private static final CustomerId CUSTOMER = new CustomerId(UUID.fromString("00000000-0000-7000-8000-0000000000aa"));
    private static final CustomerId OTHER = new CustomerId(UUID.fromString("00000000-0000-7000-8000-0000000000bb"));
    private static final InvoiceId INVOICE =
            new InvoiceId(UUID.fromString("00000000-0000-7000-8000-0000000000e1"));
    private static final Money AMOUNT = Money.of("12.00", "USD");

    private final FakeIdGenerator ids = new FakeIdGenerator();
    private final Clock clock = Clock.fixed(Instant.parse("2026-12-19T10:00:00Z"), ZoneOffset.UTC);
    private final InMemoryPaymentMethodRepository paymentMethods = new InMemoryPaymentMethodRepository();
    private final InMemoryPaymentAttemptRepository attempts = new InMemoryPaymentAttemptRepository();

    private final List<String> charges = new ArrayList<>();
    private final List<PaymentAttemptStatus> storedDuringCall = new ArrayList<>();
    private Supplier<ChargeOutcome> answer = () -> new ChargeOutcome.Succeeded("ch_1");

    private final PaymentProvider provider = new PaymentProvider() {
        @Override
        public AttachedCard attach(String token) {
            throw new AssertionError("Charging must not attach a card");
        }

        @Override
        public ChargeOutcome charge(String cardReference, Money amount, String idempotencyKey) {
            charges.add(cardReference + " " + amount + " " + idempotencyKey);
            attempts.of(INVOICE).forEach(attempt -> storedDuringCall.add(attempt.status()));
            return answer.get();
        }
    };

    private final ChargeCard useCase = new ChargeCard(paymentMethods, attempts, provider, ids, clock);
    private final PaymentMethod card = addCard(CUSTOMER);

    @Test
    void savesAPendingAttemptBeforeCallingTheProviderWithItsIdAsTheKey() {
        ChargeResult result = charge();

        assertThat(storedDuringCall).containsExactly(PaymentAttemptStatus.PENDING);
        assertThat(charges).containsExactly("pm_" + CUSTOMER.value() + " 12.00 USD " + result.attemptId().value());
    }

    @Test
    void reportsAndSavesASuccess() {
        ChargeResult result = charge();

        assertThat(result).isEqualTo(
                new ChargeResult(result.attemptId(), ChargeResult.Status.SUCCEEDED, null, false));
        assertThat(saved(result).status()).isEqualTo(PaymentAttemptStatus.SUCCEEDED);
        assertThat(saved(result).providerReference()).isEqualTo("ch_1");
    }

    @Test
    void reportsAndSavesADecline() {
        answer = () -> new ChargeOutcome.Declined("insufficient_funds", true);

        ChargeResult result = charge();

        assertThat(result).isEqualTo(
                new ChargeResult(result.attemptId(), ChargeResult.Status.FAILED, "insufficient_funds", true));
        assertThat(saved(result).declineCode()).isEqualTo("insufficient_funds");
    }

    @ParameterizedTest
    @MethodSource("providerFailures")
    void recordsUnknownWhenTheProviderGivesNoAnswer(RuntimeException failure) {
        answer = () -> {
            throw failure;
        };

        ChargeResult result = charge();

        assertThat(result).isEqualTo(new ChargeResult(result.attemptId(), ChargeResult.Status.UNKNOWN, null, false));
        assertThat(saved(result).status()).isEqualTo(PaymentAttemptStatus.UNKNOWN);
    }

    static List<RuntimeException> providerFailures() {
        return List.of(new ProviderTimeoutException("timed out"), new IllegalStateException("broken"));
    }

    @Test
    void shortensAnOverlongDeclineCode() {
        answer = () -> new ChargeOutcome.Declined("c".repeat(50) + "_cut", true);

        ChargeResult result = charge();

        assertThat(result).isEqualTo(
                new ChargeResult(result.attemptId(), ChargeResult.Status.FAILED, "c".repeat(50), true));
        assertThat(saved(result).status()).isEqualTo(PaymentAttemptStatus.FAILED);
        assertThat(saved(result).declineCode()).isEqualTo("c".repeat(50));
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {"", " "})
    void recordsADeclineWithoutACodeAsUnspecified(String code) {
        answer = () -> new ChargeOutcome.Declined(code, true);

        ChargeResult result = charge();

        assertThat(result).isEqualTo(
                new ChargeResult(result.attemptId(), ChargeResult.Status.FAILED, "unspecified", true));
        assertThat(saved(result).status()).isEqualTo(PaymentAttemptStatus.FAILED);
        assertThat(saved(result).declineCode()).isEqualTo("unspecified");
    }

    @ParameterizedTest
    @NullSource
    @MethodSource("successesWithAnUnusableReference")
    void recordsUnknownForAnUnusableAnswerAndBlocksASecondCharge(ChargeOutcome outcome) {
        answer = () -> outcome;

        ChargeResult result = charge();

        assertThat(result).isEqualTo(new ChargeResult(result.attemptId(), ChargeResult.Status.UNKNOWN, null, false));
        assertThat(saved(result).status()).isEqualTo(PaymentAttemptStatus.UNKNOWN);
        assertRejected(this::charge, DuplicateException.class, "payment.attempt_in_progress");
        assertThat(charges).hasSize(1);
    }

    static List<ChargeOutcome> successesWithAnUnusableReference() {
        return List.of(new ChargeOutcome.Succeeded(null), new ChargeOutcome.Succeeded(" "),
                new ChargeOutcome.Succeeded("r".repeat(256)));
    }

    @Test
    void numbersARetryAfterADecline() {
        answer = () -> new ChargeOutcome.Declined("insufficient_funds", true);
        ChargeResult first = charge();
        answer = () -> new ChargeOutcome.Succeeded("ch_2");

        ChargeResult second = charge();

        assertThat(saved(first).attemptNumber()).isEqualTo(1);
        assertThat(saved(second).attemptNumber()).isEqualTo(2);
    }

    @Test
    void doesNotChargeAPaidInvoiceAgain() {
        charge();

        assertRejected(this::charge, DuplicateException.class, "payment.invoice_already_paid");
        assertThat(charges).hasSize(1);
    }

    @Test
    void doesNotChargeAgainWhileTheOutcomeIsUnknown() {
        answer = () -> {
            throw new ProviderTimeoutException("timed out");
        };
        charge();

        assertRejected(this::charge, DuplicateException.class, "payment.attempt_in_progress");
        assertThat(charges).hasSize(1);
    }

    @Test
    void leavesTheAttemptPendingWhenTheOutcomeCannotBeSaved() {
        attempts.failUpdates = true;

        assertThatThrownBy(this::charge).isInstanceOf(IllegalStateException.class);

        assertThat(attempts.of(INVOICE)).singleElement()
                .satisfies(attempt -> assertThat(attempt.status()).isEqualTo(PaymentAttemptStatus.PENDING));
        attempts.failUpdates = false;
        assertRejected(this::charge, DuplicateException.class, "payment.attempt_in_progress");
        assertThat(charges).hasSize(1);
    }

    @Test
    void refusesAMissingCardAndAnotherCustomersCardAlike() {
        PaymentMethodId missing = new PaymentMethodId(UUID.fromString("00000000-0000-7000-8000-00000000ffff"));

        assertRejected(() -> useCase.charge(INVOICE, CUSTOMER, missing, AMOUNT),
                NotFoundException.class, "payment_method.not_found");
        assertRejected(() -> useCase.charge(INVOICE, OTHER, card.id(), AMOUNT),
                NotFoundException.class, "payment_method.not_found");
        assertThat(attempts.of(INVOICE)).isEmpty();
        assertThat(charges).isEmpty();
    }

    @Test
    void refusesAZeroAmountWithoutRecordingAnAttempt() {
        assertRejected(() -> useCase.charge(INVOICE, CUSTOMER, card.id(), Money.of("0", "USD")),
                DomainValidationException.class, "payment.amount_not_positive");
        assertThat(attempts.of(INVOICE)).isEmpty();
        assertThat(charges).isEmpty();
    }

    private ChargeResult charge() {
        return useCase.charge(INVOICE, CUSTOMER, card.id(), AMOUNT);
    }

    private PaymentAttempt saved(ChargeResult result) {
        return attempts.findById(result.attemptId()).orElseThrow();
    }

    private PaymentMethod addCard(CustomerId owner) {
        PaymentMethod method = PaymentMethod.create(ids, clock, owner, "pm_" + owner.value(), CardBrand.VISA, "4242",
                YearMonth.of(2029, 12));
        paymentMethods.add(method);
        return method;
    }

    private static void assertRejected(Runnable action, Class<? extends DomainException> type, String code) {
        assertThatThrownBy(action::run)
                .isInstanceOfSatisfying(type, e -> assertThat(e.code()).isEqualTo(code));
    }
}

package com.alonlerner.billing.payments.application;

import com.alonlerner.billing.payments.ChargeResult;
import com.alonlerner.billing.payments.PaymentMethodId;
import com.alonlerner.billing.payments.domain.PaymentAttempt;
import com.alonlerner.billing.payments.domain.PaymentMethod;
import com.alonlerner.billing.payments.port.ChargeOutcome;
import com.alonlerner.billing.payments.port.PaymentAttemptRepository;
import com.alonlerner.billing.payments.port.PaymentMethodRepository;
import com.alonlerner.billing.payments.port.PaymentProvider;
import com.alonlerner.billing.shared.CustomerId;
import com.alonlerner.billing.shared.IdGenerator;
import com.alonlerner.billing.shared.InvoiceId;
import com.alonlerner.billing.shared.Money;
import com.alonlerner.billing.shared.NotFoundException;
import java.time.Clock;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Records a PENDING attempt, calls the provider, then records the outcome, each in its own transaction (D38).
 * {@code NEVER} makes a caller's transaction an error: rolling it back would erase the record of a charge. If
 * saving the outcome fails, the attempt stays PENDING, which blocks another charge until it is resolved.
 */
@Service
class ChargeCard {

    private static final Logger log = LoggerFactory.getLogger(ChargeCard.class);
    private static final String UNSPECIFIED_DECLINE = "unspecified";

    private final PaymentMethodRepository paymentMethods;
    private final PaymentAttemptRepository attempts;
    private final PaymentProvider provider;
    private final IdGenerator ids;
    private final Clock clock;

    ChargeCard(PaymentMethodRepository paymentMethods, PaymentAttemptRepository attempts, PaymentProvider provider,
            IdGenerator ids, Clock clock) {
        this.paymentMethods = paymentMethods;
        this.attempts = attempts;
        this.provider = provider;
        this.ids = ids;
        this.clock = clock;
    }

    @Transactional(propagation = Propagation.NEVER)
    public ChargeResult charge(InvoiceId invoiceId, CustomerId customerId, PaymentMethodId paymentMethodId,
            Money amount) {
        // Another customer's card is reported like a missing one, so the answer doesn't reveal that it exists.
        PaymentMethod card = paymentMethods.findById(paymentMethodId)
                .filter(found -> found.customerId().equals(customerId))
                .orElseThrow(() -> new NotFoundException("payment_method.not_found", "Payment method not found"));
        PaymentAttempt attempt = PaymentAttempt.create(ids, clock, invoiceId, card.id(), amount,
                attempts.highestAttemptNumber(invoiceId) + 1);
        attempts.add(attempt);

        callProvider(card, attempt);
        attempts.update(attempt);
        return resultOf(attempt);
    }

    private void callProvider(PaymentMethod card, PaymentAttempt attempt) {
        try {
            ChargeOutcome outcome = provider.charge(card.token(), attempt.amount(), attempt.idempotencyKey());
            switch (outcome) {
                case ChargeOutcome.Succeeded succeeded -> attempt.succeed(clock, succeeded.reference());
                case ChargeOutcome.Declined declined ->
                        attempt.fail(clock, storableDeclineCode(declined.code(), attempt), declined.retryable());
                case null -> throw new IllegalStateException("The payment provider returned no outcome");
            }
        } catch (RuntimeException e) {
            // A timeout, any other failure, or a success we can't record: the money may have moved, so assume
            // neither result (D69). The attempt is still PENDING, because a refused outcome changes nothing.
            log.warn("No usable answer from the payment provider for attempt {}", attempt.id().value(), e);
            attempt.markUnknown(clock);
        }
    }

    /** A decline is certain whatever its code looks like, so a bad code is repaired, not refused (D69). */
    private static String storableDeclineCode(String code, PaymentAttempt attempt) {
        if (code == null || code.isBlank()) {
            log.warn("The payment provider declined attempt {} without a code", attempt.id().value());
            return UNSPECIFIED_DECLINE;
        }
        if (code.length() > PaymentAttempt.MAX_DECLINE_CODE_LENGTH) {
            log.warn("Shortened the decline code for attempt {}: {}", attempt.id().value(), code);
            return code.substring(0, PaymentAttempt.MAX_DECLINE_CODE_LENGTH);
        }
        return code;
    }

    private static ChargeResult resultOf(PaymentAttempt attempt) {
        ChargeResult.Status status = switch (attempt.status()) {
            case SUCCEEDED -> ChargeResult.Status.SUCCEEDED;
            case FAILED -> ChargeResult.Status.FAILED;
            case UNKNOWN -> ChargeResult.Status.UNKNOWN;
            case PENDING -> throw new IllegalStateException("The attempt has no outcome yet");
        };
        return new ChargeResult(attempt.id(), status, attempt.declineCode(), Boolean.TRUE.equals(attempt.retryable()));
    }
}

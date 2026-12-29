package com.alonlerner.billing.payments.domain;

import com.alonlerner.billing.payments.PaymentAttemptId;
import com.alonlerner.billing.payments.PaymentMethodId;
import com.alonlerner.billing.shared.DomainValidationException;
import com.alonlerner.billing.shared.IdGenerator;
import com.alonlerner.billing.shared.InvalidStateTransitionException;
import com.alonlerner.billing.shared.InvoiceId;
import com.alonlerner.billing.shared.Money;
import java.time.Clock;
import java.time.Instant;

/**
 * One request to charge a card for an invoice. It is saved as PENDING before the provider is called, so that a
 * crash during the call still leaves a record.
 */
public final class PaymentAttempt {

    public static final int MAX_DECLINE_CODE_LENGTH = 50;
    private static final int MAX_PROVIDER_REFERENCE_LENGTH = 255;

    private final PaymentAttemptId id;
    private final InvoiceId invoiceId;
    private final PaymentMethodId paymentMethodId;
    private final Money amount;
    private final int attemptNumber;
    private final Instant createdAt;
    private PaymentAttemptStatus status;
    private String providerReference;
    private String declineCode;
    private Boolean retryable;
    private Instant completedAt;

    private PaymentAttempt(PaymentAttemptId id, InvoiceId invoiceId, PaymentMethodId paymentMethodId, Money amount,
            int attemptNumber, PaymentAttemptStatus status, String providerReference, String declineCode,
            Boolean retryable, Instant completedAt, Instant createdAt) {
        this.id = id;
        this.invoiceId = invoiceId;
        this.paymentMethodId = paymentMethodId;
        this.amount = amount;
        this.attemptNumber = attemptNumber;
        this.status = status;
        this.providerReference = providerReference;
        this.declineCode = declineCode;
        this.retryable = retryable;
        this.completedAt = completedAt;
        this.createdAt = createdAt;
    }

    public static PaymentAttempt create(IdGenerator ids, Clock clock, InvoiceId invoiceId,
            PaymentMethodId paymentMethodId, Money amount, int attemptNumber) {
        if (invoiceId == null) {
            throw new DomainValidationException("payment.invoice_required", "Invoice is required");
        }
        if (paymentMethodId == null) {
            throw new DomainValidationException("payment.payment_method_required", "Payment method is required");
        }
        if (amount == null) {
            throw new DomainValidationException("payment.amount_required", "Amount is required");
        }
        if (amount.isNegative() || amount.isZero()) {
            throw new DomainValidationException("payment.amount_not_positive",
                    "A charge must be for more than zero: " + amount);
        }
        if (attemptNumber < 1) {
            throw new DomainValidationException("payment.attempt_number_invalid",
                    "Attempt number must be at least 1: " + attemptNumber);
        }
        return new PaymentAttempt(new PaymentAttemptId(ids.newId()), invoiceId, paymentMethodId, amount,
                attemptNumber, PaymentAttemptStatus.PENDING, null, null, null, null, clock.instant());
    }

    /** Rebuilds a stored attempt as it was saved. No validation. */
    public static PaymentAttempt restore(PaymentAttemptId id, InvoiceId invoiceId, PaymentMethodId paymentMethodId,
            Money amount, int attemptNumber, PaymentAttemptStatus status, String providerReference,
            String declineCode, Boolean retryable, Instant completedAt, Instant createdAt) {
        return new PaymentAttempt(id, invoiceId, paymentMethodId, amount, attemptNumber, status, providerReference,
                declineCode, retryable, completedAt, createdAt);
    }

    /** The provider took the money. */
    public void succeed(Clock clock, String reference) {
        requirePending();
        if (reference == null || reference.isBlank()) {
            throw new DomainValidationException("payment.provider_reference_required",
                    "Provider reference is required");
        }
        if (reference.length() > MAX_PROVIDER_REFERENCE_LENGTH) {
            throw new DomainValidationException("payment.provider_reference_too_long",
                    "Provider reference is longer than " + MAX_PROVIDER_REFERENCE_LENGTH + " characters");
        }
        providerReference = reference;
        complete(clock, PaymentAttemptStatus.SUCCEEDED);
    }

    /** The provider declined. {@code mayRetry} says whether the same card may succeed later. */
    public void fail(Clock clock, String code, boolean mayRetry) {
        requirePending();
        if (code == null || code.isBlank()) {
            throw new DomainValidationException("payment.decline_code_required", "Decline code is required");
        }
        if (code.length() > MAX_DECLINE_CODE_LENGTH) {
            throw new DomainValidationException("payment.decline_code_too_long",
                    "Decline code is longer than " + MAX_DECLINE_CODE_LENGTH + " characters");
        }
        declineCode = code;
        retryable = mayRetry;
        complete(clock, PaymentAttemptStatus.FAILED);
    }

    public void markUnknown(Clock clock) {
        requirePending();
        complete(clock, PaymentAttemptStatus.UNKNOWN);
    }

    /**
     * Sent to the provider with the charge. It is the attempt's ID, so sending the same attempt again cannot charge
     * twice, while a new attempt is a new charge.
     */
    public String idempotencyKey() {
        return id.value().toString();
    }

    public PaymentAttemptId id() {
        return id;
    }

    public InvoiceId invoiceId() {
        return invoiceId;
    }

    public PaymentMethodId paymentMethodId() {
        return paymentMethodId;
    }

    public Money amount() {
        return amount;
    }

    public int attemptNumber() {
        return attemptNumber;
    }

    public PaymentAttemptStatus status() {
        return status;
    }

    /** Set only when SUCCEEDED. */
    public String providerReference() {
        return providerReference;
    }

    /** Set only when FAILED. */
    public String declineCode() {
        return declineCode;
    }

    /** Set only when FAILED, otherwise null. */
    public Boolean retryable() {
        return retryable;
    }

    /** When the attempt stopped being PENDING, or null. */
    public Instant completedAt() {
        return completedAt;
    }

    public Instant createdAt() {
        return createdAt;
    }

    @Override
    public boolean equals(Object other) {
        return other instanceof PaymentAttempt attempt && id.equals(attempt.id);
    }

    @Override
    public int hashCode() {
        return id.hashCode();
    }

    private void complete(Clock clock, PaymentAttemptStatus outcome) {
        status = outcome;
        completedAt = clock.instant();
    }

    private void requirePending() {
        if (status != PaymentAttemptStatus.PENDING) {
            throw new InvalidStateTransitionException("payment.attempt_not_pending",
                    "Payment attempt is " + status + ", not PENDING");
        }
    }
}

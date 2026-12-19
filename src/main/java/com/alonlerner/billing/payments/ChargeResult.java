package com.alonlerner.billing.payments;

/**
 * How a charge ended. {@code declineCode} and {@code retryable} describe a FAILED charge, and are null and false
 * otherwise.
 */
public record ChargeResult(PaymentAttemptId attemptId, Status status, String declineCode, boolean retryable) {

    public enum Status {
        SUCCEEDED,
        /** Declined: no money moved. */
        FAILED,
        /** The provider gave no answer. Don't charge again: the money may have moved. */
        UNKNOWN
    }
}

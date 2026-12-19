package com.alonlerner.billing.payments.domain;

public enum PaymentAttemptStatus {
    /** Saved before the provider is called: the call is in flight, or the service stopped during it. */
    PENDING,
    SUCCEEDED,
    /** The provider declined the charge. */
    FAILED,
    /** The provider gave no answer, so the money may or may not have moved. */
    UNKNOWN
}

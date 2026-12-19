package com.alonlerner.billing.payments.port;

/** The provider's answer to a charge. No answer at all is a {@link ProviderTimeoutException}. */
public sealed interface ChargeOutcome {

    record Succeeded(String reference) implements ChargeOutcome {
    }

    /** {@code retryable} says whether the same card may succeed later. */
    record Declined(String code, boolean retryable) implements ChargeOutcome {
    }
}

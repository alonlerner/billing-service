package com.alonlerner.billing.payments.port;

import com.alonlerner.billing.shared.DomainValidationException;
import com.alonlerner.billing.shared.Money;

public interface PaymentProvider {

    /**
     * Exchanges a one-time token for a lasting card reference.
     *
     * @throws DomainValidationException with code {@code payment_method.token_unknown} or
     *         {@code payment_method.declined}
     */
    AttachedCard attach(String token);

    /**
     * Charges an attached card. A repeated idempotency key returns the first result instead of charging again.
     *
     * @throws ProviderTimeoutException if the provider did not answer
     */
    ChargeOutcome charge(String cardReference, Money amount, String idempotencyKey);
}

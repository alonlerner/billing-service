package com.alonlerner.billing.payments.port;

import com.alonlerner.billing.shared.DomainValidationException;

public interface PaymentProvider {

    /**
     * Exchanges a one-time token for a lasting card reference.
     *
     * @throws DomainValidationException with code {@code payment_method.token_unknown} or
     *         {@code payment_method.declined}
     */
    AttachedCard attach(String token);
}

package com.alonlerner.billing.payments;

import com.alonlerner.billing.shared.CustomerId;
import com.alonlerner.billing.shared.DomainValidationException;
import com.alonlerner.billing.shared.DuplicateException;

/** The only way other modules call payments. */
public interface PaymentsApi {

    /**
     * Attaches the card behind a one-time token to the customer and saves it. The caller has already confirmed
     * that the customer exists. Calls the payment provider, so don't call it inside a transaction.
     *
     * @throws DomainValidationException with code {@code payment_method.token_required},
     *         {@code payment_method.token_unknown} or {@code payment_method.declined}
     * @throws DuplicateException with code {@code payment_method.duplicate}
     */
    PaymentMethodDetails addPaymentMethod(CustomerId customerId, String token);
}

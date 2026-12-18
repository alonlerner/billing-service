package com.alonlerner.billing.payments.port;

import com.alonlerner.billing.payments.PaymentMethodId;
import com.alonlerner.billing.payments.domain.PaymentMethod;
import com.alonlerner.billing.shared.DuplicateException;
import java.util.Optional;

public interface PaymentMethodRepository {

    /**
     * Saves a new payment method. Billing has already confirmed that its customer exists.
     *
     * @throws DuplicateException with code {@code payment_method.duplicate} if another payment method has the same
     *         token
     */
    void add(PaymentMethod paymentMethod);

    Optional<PaymentMethod> findById(PaymentMethodId id);
}

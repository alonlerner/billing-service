package com.alonlerner.billing.payments;

import com.alonlerner.billing.shared.DomainValidationException;
import java.util.UUID;

/** Part of the payments API: billing refers to a card by this ID, for example on a subscription. */
public record PaymentMethodId(UUID value) {

    public PaymentMethodId {
        if (value == null) {
            throw new DomainValidationException("payment_method.id_required", "Payment method ID is required");
        }
    }
}

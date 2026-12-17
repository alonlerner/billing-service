package com.alonlerner.billing.shared;

import java.util.UUID;

/** Shared because other modules refer to customers, for example to own a payment method. */
public record CustomerId(UUID value) {

    public CustomerId {
        if (value == null) {
            throw new DomainValidationException("customer.id_required", "Customer ID is required");
        }
    }
}

package com.alonlerner.billing.billing.domain;

import com.alonlerner.billing.shared.DomainValidationException;
import java.util.UUID;

public record InvoiceId(UUID value) {

    public InvoiceId {
        if (value == null) {
            throw new DomainValidationException("invoice.id_required", "Invoice ID is required");
        }
    }
}

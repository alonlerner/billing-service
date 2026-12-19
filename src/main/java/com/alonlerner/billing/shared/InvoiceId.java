package com.alonlerner.billing.shared;

import java.util.UUID;

/** Shared because payments records which invoice each attempt pays for. */
public record InvoiceId(UUID value) {

    public InvoiceId {
        if (value == null) {
            throw new DomainValidationException("invoice.id_required", "Invoice ID is required");
        }
    }
}

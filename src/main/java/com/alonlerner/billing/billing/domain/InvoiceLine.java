package com.alonlerner.billing.billing.domain;

import com.alonlerner.billing.shared.DomainValidationException;
import com.alonlerner.billing.shared.Money;

/** One charge on an invoice. It holds copies of what was billed, so it never changes when a plan does. */
public record InvoiceLine(String description, Money amount) {

    public InvoiceLine {
        if (description == null || description.isBlank()) {
            throw new DomainValidationException("invoice.line_description_required", "Line description is required");
        }
        if (amount == null) {
            throw new DomainValidationException("invoice.line_amount_required", "Line amount is required");
        }
    }
}

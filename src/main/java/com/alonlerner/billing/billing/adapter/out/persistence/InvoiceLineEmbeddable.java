package com.alonlerner.billing.billing.adapter.out.persistence;

import com.alonlerner.billing.billing.domain.InvoiceLine;
import com.alonlerner.billing.shared.Money;
import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import java.math.BigDecimal;
import java.util.Currency;

/** A row of invoice_lines. The currency is the invoice's, so a line holds only an amount. */
@Embeddable
class InvoiceLineEmbeddable {

    @Column(name = "description", nullable = false, length = 200)
    private String description;

    @Column(name = "amount", nullable = false, precision = 12, scale = 2)
    private BigDecimal amount;

    protected InvoiceLineEmbeddable() {
    }

    static InvoiceLineEmbeddable fromDomain(InvoiceLine line) {
        InvoiceLineEmbeddable embeddable = new InvoiceLineEmbeddable();
        embeddable.description = line.description();
        embeddable.amount = line.amount().amount();
        return embeddable;
    }

    InvoiceLine toDomain(Currency currency) {
        return new InvoiceLine(description, Money.of(amount, currency));
    }
}

package com.alonlerner.billing.billing.adapter.in.web;

import com.alonlerner.billing.billing.domain.Invoice;
import com.alonlerner.billing.billing.domain.InvoiceStatus;
import java.time.Instant;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/** An invoice as it appears in a list. */
record InvoiceSummaryResponse(UUID id, String number, UUID subscriptionId, PeriodJson period, MoneyJson total,
        InvoiceStatus status, @Nullable Instant paidAt, Instant createdAt) {

    static InvoiceSummaryResponse from(Invoice invoice) {
        return new InvoiceSummaryResponse(invoice.id().value(), invoice.displayNumber(),
                invoice.subscriptionId().value(), PeriodJson.from(invoice.period()), MoneyJson.from(invoice.total()),
                invoice.status(), invoice.paidAt(), invoice.createdAt());
    }
}

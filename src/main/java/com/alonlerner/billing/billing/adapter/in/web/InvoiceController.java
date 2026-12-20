package com.alonlerner.billing.billing.adapter.in.web;

import com.alonlerner.billing.billing.application.InvoiceQueries;
import com.alonlerner.billing.shared.CustomerId;
import com.alonlerner.billing.shared.InvoiceId;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** A customer's billing history. */
@RestController
class InvoiceController {

    private final InvoiceQueries invoiceQueries;

    InvoiceController(InvoiceQueries invoiceQueries) {
        this.invoiceQueries = invoiceQueries;
    }

    @GetMapping("/v1/invoices/{id}")
    InvoiceDetailResponse get(@PathVariable UUID id) {
        return InvoiceDetailResponse.from(invoiceQueries.detail(new InvoiceId(id)));
    }

    /** Newest first: {@code startingAfter} continues toward older invoices (D68). */
    @GetMapping("/v1/customers/{customerId}/invoices")
    PageResponse<InvoiceSummaryResponse> list(@PathVariable UUID customerId,
            @RequestParam(required = false) @Nullable UUID startingAfter,
            @RequestParam(defaultValue = "20") int limit) {
        InvoiceId after = startingAfter == null ? null : new InvoiceId(startingAfter);
        return PageResponse.from(invoiceQueries.listForCustomer(new CustomerId(customerId), after, limit),
                InvoiceSummaryResponse::from);
    }
}

package com.alonlerner.billing.billing.application;

import com.alonlerner.billing.billing.domain.Invoice;
import com.alonlerner.billing.billing.port.InvoiceRepository;
import com.alonlerner.billing.payments.PaymentAttemptDetails;
import com.alonlerner.billing.payments.PaymentsApi;
import com.alonlerner.billing.shared.CursorPage;
import com.alonlerner.billing.shared.CustomerId;
import com.alonlerner.billing.shared.InvoiceId;
import com.alonlerner.billing.shared.NotFoundException;
import java.util.List;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional(readOnly = true)
public class InvoiceQueries {

    /** An invoice with every attempt to charge for it. */
    public record InvoiceDetail(Invoice invoice, List<PaymentAttemptDetails> attempts) {
    }

    private final InvoiceRepository invoices;
    private final CustomerQueries customers;
    private final PaymentsApi payments;

    public InvoiceQueries(InvoiceRepository invoices, CustomerQueries customers, PaymentsApi payments) {
        this.invoices = invoices;
        this.customers = customers;
        this.payments = payments;
    }

    public InvoiceDetail detail(InvoiceId id) {
        Invoice invoice = invoices.findById(id).orElseThrow(
                () -> new NotFoundException("invoice.not_found", "Invoice not found: " + id.value()));
        return new InvoiceDetail(invoice, payments.attemptsFor(id));
    }

    /**
     * A customer's invoices, newest first. See {@link InvoiceRepository#listByCustomer} for the parameters.
     *
     * @throws NotFoundException with code {@code customer.not_found}
     */
    public CursorPage<Invoice> listForCustomer(CustomerId customerId, @Nullable InvoiceId startingAfter, int limit) {
        PageLimits.require(limit);
        customers.get(customerId);
        return invoices.listByCustomer(customerId, startingAfter, limit);
    }
}

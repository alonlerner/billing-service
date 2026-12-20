package com.alonlerner.billing.billing.port;

import com.alonlerner.billing.billing.domain.Invoice;
import com.alonlerner.billing.shared.CursorPage;
import com.alonlerner.billing.shared.CustomerId;
import com.alonlerner.billing.shared.DuplicateException;
import com.alonlerner.billing.shared.InvoiceId;
import java.util.Optional;
import org.jspecify.annotations.Nullable;

public interface InvoiceRepository {

    /**
     * Saves a new invoice with its lines.
     *
     * @throws DuplicateException with code {@code invoice.period_already_billed} if the subscription already has an
     *         invoice for the period that isn't void
     */
    void add(Invoice invoice);

    /**
     * Saves the status and payment time of a stored invoice, the only parts that can change. Load it and update it
     * in the same transaction: the write then fails if another transaction changed it in between.
     */
    void update(Invoice invoice);

    Optional<Invoice> findById(InvoiceId id);

    /**
     * Lists a customer's invoices newest first, which is ID order reversed (D68).
     *
     * @param startingAfter the last ID of the previous page, or null for the first page
     * @param limit the page size, at least 1
     */
    CursorPage<Invoice> listByCustomer(CustomerId customerId, @Nullable InvoiceId startingAfter, int limit);
}

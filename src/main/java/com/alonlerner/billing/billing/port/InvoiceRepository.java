package com.alonlerner.billing.billing.port;

import com.alonlerner.billing.billing.domain.Invoice;
import com.alonlerner.billing.billing.domain.InvoiceId;
import com.alonlerner.billing.shared.DuplicateException;
import java.util.Optional;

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
}

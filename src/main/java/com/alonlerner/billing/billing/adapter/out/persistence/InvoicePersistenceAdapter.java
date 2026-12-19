package com.alonlerner.billing.billing.adapter.out.persistence;

import com.alonlerner.billing.billing.domain.Invoice;
import com.alonlerner.billing.billing.domain.InvoiceId;
import com.alonlerner.billing.billing.port.InvoiceNumbers;
import com.alonlerner.billing.billing.port.InvoiceRepository;
import com.alonlerner.billing.platform.persistence.ConstraintViolations;
import com.alonlerner.billing.shared.DuplicateException;
import java.util.Optional;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Component;

@Component
class InvoicePersistenceAdapter implements InvoiceRepository, InvoiceNumbers {

    private static final String ONE_LIVE_INVOICE_PER_PERIOD = "uq_invoices_live_period";

    private final InvoiceJpaRepository invoices;

    InvoicePersistenceAdapter(InvoiceJpaRepository invoices) {
        this.invoices = invoices;
    }

    @Override
    public long next() {
        return invoices.nextNumber();
    }

    @Override
    public void add(Invoice invoice) {
        try {
            // Flush now, so a period billed twice fails here and can be translated, not later at commit.
            invoices.saveAndFlush(InvoiceJpaEntity.fromDomain(invoice));
        } catch (DataIntegrityViolationException e) {
            if (ConstraintViolations.violates(e, ONE_LIVE_INVOICE_PER_PERIOD)) {
                throw new DuplicateException("invoice.period_already_billed",
                        "The subscription already has an invoice for this period");
            }
            throw e;
        }
    }

    @Override
    public void update(Invoice invoice) {
        // Within the caller's transaction this is the entity loaded earlier, with the version read then.
        InvoiceJpaEntity entity = invoices.findById(invoice.id().value()).orElseThrow(
                () -> new IllegalStateException(
                        "Cannot update an invoice that was never added: " + invoice.id().value()));
        entity.apply(invoice);
        // Flush now: a later insert must see this change, for example a voided invoice freeing its period.
        invoices.saveAndFlush(entity);
    }

    @Override
    public Optional<Invoice> findById(InvoiceId id) {
        return invoices.findById(id.value()).map(InvoiceJpaEntity::toDomain);
    }
}

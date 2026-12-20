package com.alonlerner.billing.billing.adapter.out.persistence;

import com.alonlerner.billing.billing.domain.Invoice;
import com.alonlerner.billing.billing.port.InvoiceNumbers;
import com.alonlerner.billing.billing.port.InvoiceRepository;
import com.alonlerner.billing.platform.persistence.ConstraintViolations;
import com.alonlerner.billing.shared.CursorPage;
import com.alonlerner.billing.shared.CustomerId;
import com.alonlerner.billing.shared.DuplicateException;
import com.alonlerner.billing.shared.InvoiceId;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Limit;
import org.springframework.stereotype.Component;

@Component
class InvoicePersistenceAdapter implements InvoiceRepository, InvoiceNumbers {

    private static final String ONE_LIVE_INVOICE_PER_PERIOD = "uq_invoices_live_period";

    /** The all-ones UUID sorts after every ID, so the first page needs no query of its own. */
    private static final UUID AFTER_LAST = new UUID(-1, -1);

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
    public CursorPage<Invoice> listByCustomer(CustomerId customerId, @Nullable InvoiceId startingAfter, int limit) {
        UUID before = startingAfter == null ? AFTER_LAST : startingAfter.value();
        // One row more than asked for shows whether another page follows.
        List<InvoiceJpaEntity> rows = invoices.findByCustomerIdAndIdLessThanOrderByIdDesc(
                customerId.value(), before, Limit.of(limit + 1));
        List<Invoice> page = rows.stream().limit(limit).map(InvoiceJpaEntity::toDomain).toList();
        return new CursorPage<>(page, rows.size() > limit);
    }

    @Override
    public Optional<Invoice> findById(InvoiceId id) {
        return invoices.findById(id.value()).map(InvoiceJpaEntity::toDomain);
    }
}

package com.alonlerner.billing.billing.application;

import com.alonlerner.billing.billing.domain.Invoice;
import com.alonlerner.billing.billing.port.InvoiceNumbers;
import com.alonlerner.billing.billing.port.InvoiceRepository;
import com.alonlerner.billing.shared.CursorPage;
import com.alonlerner.billing.shared.CustomerId;
import com.alonlerner.billing.shared.InvoiceId;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** Stores and returns copies, and hands out numbers. */
class InMemoryInvoiceRepository implements InvoiceRepository, InvoiceNumbers {

    private final Map<InvoiceId, Invoice> invoices = new LinkedHashMap<>();
    private long lastNumber;
    boolean failUpdates;

    @Override
    public long next() {
        return ++lastNumber;
    }

    @Override
    public void add(Invoice invoice) {
        invoices.put(invoice.id(), copy(invoice));
    }

    @Override
    public void update(Invoice invoice) {
        if (failUpdates) {
            throw new IllegalStateException("The database is down");
        }
        if (!invoices.containsKey(invoice.id())) {
            throw new IllegalStateException("Cannot update an invoice that was never added");
        }
        invoices.put(invoice.id(), copy(invoice));
    }

    @Override
    public CursorPage<Invoice> listByCustomer(CustomerId customerId, InvoiceId startingAfter, int limit) {
        List<Invoice> matching = invoices.values().stream()
                .filter(invoice -> invoice.customerId().equals(customerId))
                .filter(invoice -> startingAfter == null || key(invoice.id()).compareTo(key(startingAfter)) < 0)
                .sorted((a, b) -> key(b.id()).compareTo(key(a.id())))
                .map(InMemoryInvoiceRepository::copy)
                .toList();
        return new CursorPage<>(matching.stream().limit(limit).toList(), matching.size() > limit);
    }

    /** The ID as text sorts like the unsigned byte order Postgres uses. */
    private static String key(InvoiceId id) {
        return id.value().toString();
    }

    @Override
    public Optional<Invoice> findById(InvoiceId id) {
        return Optional.ofNullable(invoices.get(id)).map(InMemoryInvoiceRepository::copy);
    }

    List<Invoice> all() {
        return new ArrayList<>(invoices.values());
    }

    private static Invoice copy(Invoice i) {
        return Invoice.restore(i.id(), i.number(), i.subscriptionId(), i.customerId(), i.period(), i.lines(),
                i.total(), i.status(), i.paidAt(), i.createdAt());
    }
}

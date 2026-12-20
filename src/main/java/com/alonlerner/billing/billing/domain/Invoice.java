package com.alonlerner.billing.billing.domain;

import com.alonlerner.billing.shared.CustomerId;
import com.alonlerner.billing.shared.DomainValidationException;
import com.alonlerner.billing.shared.IdGenerator;
import com.alonlerner.billing.shared.InvalidStateTransitionException;
import com.alonlerner.billing.shared.InvoiceId;
import com.alonlerner.billing.shared.Money;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Locale;

/**
 * The bill for one period of a subscription. It is created OPEN with all its lines, which never change afterwards:
 * it can only be paid or voided.
 */
public final class Invoice {

    private final InvoiceId id;
    private final long number;
    private final SubscriptionId subscriptionId;
    private final CustomerId customerId;
    private final BillingPeriod period;
    private final List<InvoiceLine> lines;
    private final Money total;
    private final Instant createdAt;
    private InvoiceStatus status;
    private Instant paidAt;

    private Invoice(InvoiceId id, long number, SubscriptionId subscriptionId, CustomerId customerId,
            BillingPeriod period, List<InvoiceLine> lines, InvoiceStatus status, Instant paidAt, Instant createdAt) {
        this.id = id;
        this.number = number;
        this.subscriptionId = subscriptionId;
        this.customerId = customerId;
        this.period = period;
        this.lines = List.copyOf(lines);
        this.total = sum(this.lines);
        this.status = status;
        this.paidAt = paidAt;
        this.createdAt = createdAt;
    }

    /**
     * The invoice for one period of the subscription, billing the plan's name and price as they are now. The caller
     * takes the number from the invoice number sequence.
     */
    public static Invoice forPeriod(IdGenerator ids, Clock clock, long number, Subscription subscription, Plan plan,
            BillingPeriod period) {
        if (subscription == null) {
            throw new DomainValidationException("invoice.subscription_required", "Subscription is required");
        }
        if (plan == null) {
            throw new DomainValidationException("invoice.plan_required", "Plan is required");
        }
        if (!plan.id().equals(subscription.planId())) {
            throw new DomainValidationException("invoice.plan_mismatch", "The subscription is not to this plan");
        }
        return create(ids, clock, number, subscription.id(), subscription.customerId(), period,
                List.of(new InvoiceLine(plan.name(), plan.price())));
    }

    static Invoice create(IdGenerator ids, Clock clock, long number, SubscriptionId subscriptionId,
            CustomerId customerId, BillingPeriod period, List<InvoiceLine> lines) {
        if (number < 1) {
            throw new DomainValidationException("invoice.number_invalid",
                    "Invoice number must be at least 1: " + number);
        }
        if (period == null) {
            throw new DomainValidationException("invoice.period_required", "Billing period is required");
        }
        if (lines.isEmpty()) {
            throw new DomainValidationException("invoice.lines_required", "An invoice needs at least one line");
        }
        Invoice invoice = new Invoice(new InvoiceId(ids.newId()), number, subscriptionId, customerId, period, lines,
                InvoiceStatus.OPEN, null, clock.instant());
        if (invoice.total.isNegative()) {
            throw new DomainValidationException("invoice.total_negative",
                    "Invoice total cannot be negative: " + invoice.total);
        }
        return invoice;
    }

    /**
     * Rebuilds a stored invoice as it was saved.
     *
     * @throws IllegalStateException if the stored total is not the sum of the lines: the data is corrupt
     */
    public static Invoice restore(InvoiceId id, long number, SubscriptionId subscriptionId, CustomerId customerId,
            BillingPeriod period, List<InvoiceLine> lines, Money storedTotal, InvoiceStatus status, Instant paidAt,
            Instant createdAt) {
        Invoice invoice = new Invoice(id, number, subscriptionId, customerId, period, lines, status, paidAt,
                createdAt);
        if (!invoice.total.equals(storedTotal)) {
            throw new IllegalStateException("Invoice " + id.value() + " is stored with total " + storedTotal
                    + " but its lines add up to " + invoice.total);
        }
        return invoice;
    }

    public void markPaid(Clock clock) {
        requireOpen();
        status = InvoiceStatus.PAID;
        paidAt = clock.instant();
    }

    /** Voids the invoice. Named so because {@code void} is a Java keyword. */
    public void voidInvoice() {
        requireOpen();
        status = InvoiceStatus.VOID;
    }

    public InvoiceId id() {
        return id;
    }

    /** The human-readable number, unique across all invoices. */
    public long number() {
        return number;
    }

    /** The number as customers see it, for example INV-000123 (D66). */
    public String displayNumber() {
        // A fixed locale, so the digits never depend on where the service runs.
        return String.format(Locale.ROOT, "INV-%06d", number);
    }

    public CustomerId customerId() {
        return customerId;
    }

    public SubscriptionId subscriptionId() {
        return subscriptionId;
    }

    public BillingPeriod period() {
        return period;
    }

    public List<InvoiceLine> lines() {
        return lines;
    }

    public Money total() {
        return total;
    }

    public InvoiceStatus status() {
        return status;
    }

    /** When the invoice was paid, or null. Revenue belongs to this date. */
    public Instant paidAt() {
        return paidAt;
    }

    public Instant createdAt() {
        return createdAt;
    }

    @Override
    public boolean equals(Object other) {
        return other instanceof Invoice invoice && id.equals(invoice.id);
    }

    @Override
    public int hashCode() {
        return id.hashCode();
    }

    private void requireOpen() {
        if (status != InvoiceStatus.OPEN) {
            throw new InvalidStateTransitionException("invoice.not_open", "Invoice is " + status + ", not OPEN");
        }
    }

    private static Money sum(List<InvoiceLine> lines) {
        return lines.stream().map(InvoiceLine::amount).reduce(Money::plus).orElseThrow();
    }
}

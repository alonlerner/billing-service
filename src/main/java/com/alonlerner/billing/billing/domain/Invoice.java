package com.alonlerner.billing.billing.domain;

import com.alonlerner.billing.shared.DomainValidationException;
import com.alonlerner.billing.shared.IdGenerator;
import com.alonlerner.billing.shared.InvalidStateTransitionException;
import com.alonlerner.billing.shared.Money;
import java.time.Clock;
import java.time.Instant;
import java.util.List;

/**
 * The bill for one period of a subscription. It is created OPEN with all its lines, which never change afterwards:
 * it can only be paid or voided.
 */
public final class Invoice {

    private final InvoiceId id;
    private final SubscriptionId subscriptionId;
    private final BillingPeriod period;
    private final List<InvoiceLine> lines;
    private final Money total;
    private final Instant createdAt;
    private InvoiceStatus status;
    private Instant paidAt;

    private Invoice(InvoiceId id, SubscriptionId subscriptionId, BillingPeriod period, List<InvoiceLine> lines,
            InvoiceStatus status, Instant paidAt, Instant createdAt) {
        this.id = id;
        this.subscriptionId = subscriptionId;
        this.period = period;
        this.lines = List.copyOf(lines);
        this.total = sum(this.lines);
        this.status = status;
        this.paidAt = paidAt;
        this.createdAt = createdAt;
    }

    /** The invoice for one period of the subscription, billing the plan's name and price as they are now. */
    public static Invoice forPeriod(IdGenerator ids, Clock clock, Subscription subscription, Plan plan,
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
        return create(ids, clock, subscription.id(), period, List.of(new InvoiceLine(plan.name(), plan.price())));
    }

    static Invoice create(IdGenerator ids, Clock clock, SubscriptionId subscriptionId, BillingPeriod period,
            List<InvoiceLine> lines) {
        if (period == null) {
            throw new DomainValidationException("invoice.period_required", "Billing period is required");
        }
        if (lines.isEmpty()) {
            throw new DomainValidationException("invoice.lines_required", "An invoice needs at least one line");
        }
        Invoice invoice = new Invoice(new InvoiceId(ids.newId()), subscriptionId, period, lines, InvoiceStatus.OPEN,
                null, clock.instant());
        if (invoice.total.isNegative()) {
            throw new DomainValidationException("invoice.total_negative",
                    "Invoice total cannot be negative: " + invoice.total);
        }
        return invoice;
    }

    /** Rebuilds a stored invoice as it was saved. The total is the sum of the lines. */
    public static Invoice restore(InvoiceId id, SubscriptionId subscriptionId, BillingPeriod period,
            List<InvoiceLine> lines, InvoiceStatus status, Instant paidAt, Instant createdAt) {
        return new Invoice(id, subscriptionId, period, lines, status, paidAt, createdAt);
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

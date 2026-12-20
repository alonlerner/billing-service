package com.alonlerner.billing.billing.adapter.out.persistence;

import com.alonlerner.billing.billing.domain.BillingPeriod;
import com.alonlerner.billing.billing.domain.Invoice;
import com.alonlerner.billing.billing.domain.InvoiceStatus;
import com.alonlerner.billing.billing.domain.SubscriptionId;
import com.alonlerner.billing.shared.CustomerId;
import com.alonlerner.billing.shared.InvoiceId;
import com.alonlerner.billing.shared.Money;
import jakarta.persistence.CollectionTable;
import jakarta.persistence.Column;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Entity;
import jakarta.persistence.EntityListeners;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.OrderColumn;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Currency;
import java.util.List;
import java.util.UUID;
import org.hibernate.annotations.BatchSize;
import org.springframework.data.annotation.LastModifiedDate;
import org.springframework.data.jpa.domain.support.AuditingEntityListener;

/** An issued invoice never changes apart from its status and payment time. */
@Entity
@Table(name = "invoices")
@EntityListeners(AuditingEntityListener.class)
class InvoiceJpaEntity {

    @Id
    private UUID id;

    @Column(name = "number", nullable = false, updatable = false)
    private long number;

    @Column(name = "subscription_id", nullable = false, updatable = false)
    private UUID subscriptionId;

    @Column(name = "customer_id", nullable = false, updatable = false)
    private UUID customerId;

    @Column(name = "period_start", nullable = false, updatable = false)
    private Instant periodStart;

    @Column(name = "period_end", nullable = false, updatable = false)
    private Instant periodEnd;

    @Column(name = "total_amount", nullable = false, updatable = false, precision = 12, scale = 2)
    private BigDecimal totalAmount;

    @Column(name = "currency", nullable = false, updatable = false, length = 3)
    private String currency;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 10)
    private InvoiceStatus status;

    @Column(name = "paid_at")
    private Instant paidAt;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @LastModifiedDate
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    /** Null until the first save, which tells Spring Data that the entity is new. */
    @Version
    private Long version;

    /**
     * Eager: an invoice is never used without its lines, and it may be loaded outside a transaction. The batch size
     * is the largest page, so a page of invoices takes one query for all their lines.
     */
    @ElementCollection(fetch = FetchType.EAGER)
    @CollectionTable(name = "invoice_lines", joinColumns = @JoinColumn(name = "invoice_id"))
    @OrderColumn(name = "line_number")
    @BatchSize(size = 100)
    private List<InvoiceLineEmbeddable> lines = new ArrayList<>();

    protected InvoiceJpaEntity() {
    }

    static InvoiceJpaEntity fromDomain(Invoice invoice) {
        InvoiceJpaEntity entity = new InvoiceJpaEntity();
        entity.id = invoice.id().value();
        entity.number = invoice.number();
        entity.subscriptionId = invoice.subscriptionId().value();
        entity.customerId = invoice.customerId().value();
        entity.periodStart = invoice.period().start();
        entity.periodEnd = invoice.period().end();
        entity.totalAmount = invoice.total().amount();
        entity.currency = invoice.total().currency().getCurrencyCode();
        entity.createdAt = invoice.createdAt();
        invoice.lines().forEach(line -> entity.lines.add(InvoiceLineEmbeddable.fromDomain(line)));
        entity.apply(invoice);
        return entity;
    }

    /** Copies the changeable state of the invoice onto this entity. */
    void apply(Invoice invoice) {
        status = invoice.status();
        paidAt = invoice.paidAt();
    }

    Invoice toDomain() {
        Currency invoiceCurrency = Currency.getInstance(currency);
        return Invoice.restore(new InvoiceId(id), number, new SubscriptionId(subscriptionId),
                new CustomerId(customerId), new BillingPeriod(periodStart, periodEnd),
                lines.stream().map(line -> line.toDomain(invoiceCurrency)).toList(),
                Money.of(totalAmount, invoiceCurrency), status, paidAt, createdAt);
    }
}

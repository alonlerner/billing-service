package com.alonlerner.billing.payments.adapter.out.persistence;

import com.alonlerner.billing.payments.PaymentAttemptId;
import com.alonlerner.billing.payments.PaymentMethodId;
import com.alonlerner.billing.payments.domain.PaymentAttempt;
import com.alonlerner.billing.payments.domain.PaymentAttemptStatus;
import com.alonlerner.billing.shared.InvoiceId;
import com.alonlerner.billing.shared.Money;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EntityListeners;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.Currency;
import java.util.UUID;
import org.springframework.data.annotation.LastModifiedDate;
import org.springframework.data.jpa.domain.support.AuditingEntityListener;

/** What was charged never changes; only the outcome columns are updated. */
@Entity
@Table(name = "payment_attempts")
@EntityListeners(AuditingEntityListener.class)
class PaymentAttemptJpaEntity {

    @Id
    private UUID id;

    @Column(name = "invoice_id", nullable = false, updatable = false)
    private UUID invoiceId;

    @Column(name = "payment_method_id", nullable = false, updatable = false)
    private UUID paymentMethodId;

    @Column(name = "amount", nullable = false, updatable = false, precision = 12, scale = 2)
    private BigDecimal amount;

    @Column(name = "currency", nullable = false, updatable = false, length = 3)
    private String currency;

    @Column(name = "attempt_number", nullable = false, updatable = false)
    private int attemptNumber;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 10)
    private PaymentAttemptStatus status;

    @Column(name = "provider_reference", length = 255)
    private String providerReference;

    @Column(name = "decline_code", length = 50)
    private String declineCode;

    @Column(name = "retryable")
    private Boolean retryable;

    @Column(name = "completed_at")
    private Instant completedAt;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @LastModifiedDate
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    /** Null until the first save, which tells Spring Data that the entity is new. */
    @Version
    private Long version;

    protected PaymentAttemptJpaEntity() {
    }

    static PaymentAttemptJpaEntity fromDomain(PaymentAttempt attempt) {
        PaymentAttemptJpaEntity entity = new PaymentAttemptJpaEntity();
        entity.id = attempt.id().value();
        entity.invoiceId = attempt.invoiceId().value();
        entity.paymentMethodId = attempt.paymentMethodId().value();
        entity.amount = attempt.amount().amount();
        entity.currency = attempt.amount().currency().getCurrencyCode();
        entity.attemptNumber = attempt.attemptNumber();
        entity.createdAt = attempt.createdAt();
        entity.apply(attempt);
        return entity;
    }

    /** Copies the outcome of the attempt onto this entity. */
    void apply(PaymentAttempt attempt) {
        status = attempt.status();
        providerReference = attempt.providerReference();
        declineCode = attempt.declineCode();
        retryable = attempt.retryable();
        completedAt = attempt.completedAt();
    }

    boolean isPending() {
        return status == PaymentAttemptStatus.PENDING;
    }

    PaymentAttempt toDomain() {
        return PaymentAttempt.restore(new PaymentAttemptId(id), new InvoiceId(invoiceId),
                new PaymentMethodId(paymentMethodId), Money.of(amount, Currency.getInstance(currency)), attemptNumber,
                status, providerReference, declineCode, retryable, completedAt, createdAt);
    }
}

package com.alonlerner.billing.billing.adapter.out.persistence;

import com.alonlerner.billing.billing.domain.BillingInterval;
import com.alonlerner.billing.billing.domain.BillingPeriod;
import com.alonlerner.billing.billing.domain.PlanId;
import com.alonlerner.billing.billing.domain.Subscription;
import com.alonlerner.billing.billing.domain.SubscriptionId;
import com.alonlerner.billing.billing.domain.SubscriptionStatus;
import com.alonlerner.billing.payments.PaymentMethodId;
import com.alonlerner.billing.shared.CustomerId;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EntityListeners;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.time.Instant;
import java.util.UUID;
import org.springframework.data.annotation.LastModifiedDate;
import org.springframework.data.jpa.domain.support.AuditingEntityListener;

/** Only the status and cancellation columns are updated; renewal (stage 2) will add the period columns. */
@Entity
@Table(name = "subscriptions")
@EntityListeners(AuditingEntityListener.class)
class SubscriptionJpaEntity {

    @Id
    private UUID id;

    @Column(name = "customer_id", nullable = false, updatable = false)
    private UUID customerId;

    @Column(name = "plan_id", nullable = false, updatable = false)
    private UUID planId;

    @Column(name = "payment_method_id", nullable = false, updatable = false)
    private UUID paymentMethodId;

    @Enumerated(EnumType.STRING)
    @Column(name = "billing_interval", nullable = false, updatable = false, length = 10)
    private BillingInterval billingInterval;

    @Column(name = "anchor", nullable = false, updatable = false)
    private Instant anchor;

    @Column(name = "period_number", nullable = false, updatable = false)
    private int periodNumber;

    @Column(name = "current_period_start", nullable = false, updatable = false)
    private Instant currentPeriodStart;

    @Column(name = "current_period_end", nullable = false, updatable = false)
    private Instant currentPeriodEnd;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20)
    private SubscriptionStatus status;

    @Column(name = "cancel_at_period_end", nullable = false)
    private boolean cancelAtPeriodEnd;

    @Column(name = "canceled_at")
    private Instant canceledAt;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @LastModifiedDate
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    /** Null until the first save, which tells Spring Data that the entity is new. */
    @Version
    private Long version;

    protected SubscriptionJpaEntity() {
    }

    static SubscriptionJpaEntity fromDomain(Subscription subscription) {
        SubscriptionJpaEntity entity = new SubscriptionJpaEntity();
        entity.id = subscription.id().value();
        entity.customerId = subscription.customerId().value();
        entity.planId = subscription.planId().value();
        entity.paymentMethodId = subscription.paymentMethodId().value();
        entity.billingInterval = subscription.interval();
        entity.anchor = subscription.anchor();
        entity.periodNumber = subscription.periodNumber();
        entity.currentPeriodStart = subscription.currentPeriod().start();
        entity.currentPeriodEnd = subscription.currentPeriod().end();
        entity.createdAt = subscription.createdAt();
        entity.apply(subscription);
        return entity;
    }

    /** Copies the changeable state of the subscription onto this entity. */
    void apply(Subscription subscription) {
        status = subscription.status();
        cancelAtPeriodEnd = subscription.isCancelAtPeriodEnd();
        canceledAt = subscription.canceledAt();
    }

    Subscription toDomain() {
        return Subscription.restore(new SubscriptionId(id), new CustomerId(customerId), new PlanId(planId),
                new PaymentMethodId(paymentMethodId), billingInterval, anchor, periodNumber,
                new BillingPeriod(currentPeriodStart, currentPeriodEnd), status, cancelAtPeriodEnd, canceledAt,
                createdAt);
    }
}

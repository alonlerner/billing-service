package com.alonlerner.billing.billing.adapter.out.persistence;

import com.alonlerner.billing.billing.domain.BillingInterval;
import com.alonlerner.billing.billing.domain.Plan;
import com.alonlerner.billing.billing.domain.PlanId;
import com.alonlerner.billing.billing.domain.PlanStatus;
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

/** Plans are immutable apart from their status, so the other columns are never updated. */
@Entity
@Table(name = "plans")
@EntityListeners(AuditingEntityListener.class)
class PlanJpaEntity {

    @Id
    private UUID id;

    @Column(name = "name", nullable = false, updatable = false, length = 100)
    private String name;

    @Column(name = "price_amount", nullable = false, updatable = false, precision = 12, scale = 2)
    private BigDecimal priceAmount;

    @Column(name = "currency", nullable = false, updatable = false, length = 3)
    private String currency;

    @Enumerated(EnumType.STRING)
    @Column(name = "billing_interval", nullable = false, updatable = false, length = 10)
    private BillingInterval billingInterval;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 10)
    private PlanStatus status;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @LastModifiedDate
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    /** Null until the first save, which tells Spring Data that the entity is new. */
    @Version
    private Long version;

    protected PlanJpaEntity() {
    }

    static PlanJpaEntity fromDomain(Plan plan) {
        PlanJpaEntity entity = new PlanJpaEntity();
        entity.id = plan.id().value();
        entity.name = plan.name();
        entity.priceAmount = plan.price().amount();
        entity.currency = plan.price().currency().getCurrencyCode();
        entity.billingInterval = plan.interval();
        entity.status = plan.status();
        entity.createdAt = plan.createdAt();
        return entity;
    }

    /** Copies the changeable state of the plan onto this entity. */
    void apply(Plan plan) {
        status = plan.status();
    }

    Plan toDomain() {
        return Plan.restore(new PlanId(id), name, Money.of(priceAmount, Currency.getInstance(currency)),
                billingInterval, status, createdAt);
    }
}

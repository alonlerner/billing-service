package com.alonlerner.billing.payments.adapter.out.persistence;

import com.alonlerner.billing.payments.PaymentMethodId;
import com.alonlerner.billing.payments.domain.CardBrand;
import com.alonlerner.billing.payments.domain.PaymentMethod;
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
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.UUID;
import org.springframework.data.annotation.LastModifiedDate;
import org.springframework.data.jpa.domain.support.AuditingEntityListener;

@Entity
@Table(name = "payment_methods")
@EntityListeners(AuditingEntityListener.class)
class PaymentMethodJpaEntity {

    @Id
    private UUID id;

    @Column(name = "customer_id", nullable = false, updatable = false)
    private UUID customerId;

    @Column(name = "token", nullable = false, updatable = false, length = 255)
    private String token;

    @Enumerated(EnumType.STRING)
    @Column(name = "brand", nullable = false, updatable = false, length = 20)
    private CardBrand brand;

    @Column(name = "last4", nullable = false, updatable = false, length = 4)
    private String last4;

    /** The first day of the expiry month; the domain works with the month itself. */
    @Column(name = "expiry_month", nullable = false, updatable = false)
    private LocalDate expiryMonth;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @LastModifiedDate
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    /** Null until the first save, which tells Spring Data that the entity is new. */
    @Version
    private Long version;

    protected PaymentMethodJpaEntity() {
    }

    static PaymentMethodJpaEntity fromDomain(PaymentMethod paymentMethod) {
        PaymentMethodJpaEntity entity = new PaymentMethodJpaEntity();
        entity.id = paymentMethod.id().value();
        entity.customerId = paymentMethod.customerId().value();
        entity.token = paymentMethod.token();
        entity.brand = paymentMethod.brand();
        entity.last4 = paymentMethod.last4();
        entity.expiryMonth = paymentMethod.expiry().atDay(1);
        entity.createdAt = paymentMethod.createdAt();
        return entity;
    }

    PaymentMethod toDomain() {
        return PaymentMethod.restore(new PaymentMethodId(id), new CustomerId(customerId), token, brand, last4,
                YearMonth.from(expiryMonth), createdAt);
    }
}

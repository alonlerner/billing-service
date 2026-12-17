package com.alonlerner.billing.billing.adapter.out.persistence;

import com.alonlerner.billing.billing.domain.Customer;
import com.alonlerner.billing.shared.CustomerId;
import com.alonlerner.billing.shared.Email;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EntityListeners;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.time.Instant;
import java.util.UUID;
import org.springframework.data.annotation.LastModifiedDate;
import org.springframework.data.jpa.domain.support.AuditingEntityListener;

@Entity
@Table(name = "customers")
@EntityListeners(AuditingEntityListener.class)
class CustomerJpaEntity {

    @Id
    private UUID id;

    @Column(name = "name", nullable = false, length = 200)
    private String name;

    @Column(name = "email", nullable = false, length = 320)
    private String email;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @LastModifiedDate
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    /** Null until the first save, which tells Spring Data that the entity is new. */
    @Version
    private Long version;

    protected CustomerJpaEntity() {
    }

    static CustomerJpaEntity fromDomain(Customer customer) {
        CustomerJpaEntity entity = new CustomerJpaEntity();
        entity.id = customer.id().value();
        entity.name = customer.name();
        entity.email = customer.email().value();
        entity.createdAt = customer.createdAt();
        return entity;
    }

    Customer toDomain() {
        return Customer.restore(new CustomerId(id), name, Email.of(email), createdAt);
    }
}

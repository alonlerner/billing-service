package com.alonlerner.billing.payments.adapter.out.persistence;

import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

interface PaymentMethodJpaRepository extends JpaRepository<PaymentMethodJpaEntity, UUID> {
}

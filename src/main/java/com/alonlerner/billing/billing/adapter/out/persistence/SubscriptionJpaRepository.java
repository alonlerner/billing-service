package com.alonlerner.billing.billing.adapter.out.persistence;

import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

interface SubscriptionJpaRepository extends JpaRepository<SubscriptionJpaEntity, UUID> {
}

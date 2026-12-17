package com.alonlerner.billing.billing.adapter.out.persistence;

import com.alonlerner.billing.billing.domain.PlanStatus;
import java.util.List;
import java.util.UUID;
import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.JpaRepository;

interface PlanJpaRepository extends JpaRepository<PlanJpaEntity, UUID> {

    List<PlanJpaEntity> findByIdGreaterThanOrderById(UUID after, Limit limit);

    List<PlanJpaEntity> findByStatusAndIdGreaterThanOrderById(PlanStatus status, UUID after, Limit limit);
}

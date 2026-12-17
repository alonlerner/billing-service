package com.alonlerner.billing.billing.adapter.out.persistence;

import com.alonlerner.billing.billing.domain.Plan;
import com.alonlerner.billing.billing.domain.PlanId;
import com.alonlerner.billing.billing.domain.PlanStatus;
import com.alonlerner.billing.billing.port.PlanRepository;
import com.alonlerner.billing.platform.persistence.ConstraintViolations;
import com.alonlerner.billing.shared.CursorPage;
import com.alonlerner.billing.shared.DuplicateException;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Limit;
import org.springframework.stereotype.Component;

@Component
class PlanPersistenceAdapter implements PlanRepository {

    private static final String UNIQUE_ACTIVE_NAME = "uq_plans_active_name";

    /** The nil UUID sorts before every ID, so the first page needs no query of its own. */
    private static final UUID BEFORE_FIRST = new UUID(0, 0);

    private final PlanJpaRepository plans;

    PlanPersistenceAdapter(PlanJpaRepository plans) {
        this.plans = plans;
    }

    @Override
    public void add(Plan plan) {
        try {
            // Flush now, so a taken name fails here and can be translated, not later at commit.
            plans.saveAndFlush(PlanJpaEntity.fromDomain(plan));
        } catch (DataIntegrityViolationException e) {
            if (ConstraintViolations.violates(e, UNIQUE_ACTIVE_NAME)) {
                throw new DuplicateException("plan.name_taken",
                        "An active plan already uses this name: " + plan.name());
            }
            throw e;
        }
    }

    @Override
    public void update(Plan plan) {
        // Within the caller's transaction this is the entity loaded earlier, with the version read then.
        PlanJpaEntity entity = plans.findById(plan.id().value()).orElseThrow(
                () -> new IllegalStateException("Cannot update a plan that was never added: " + plan.id().value()));
        entity.apply(plan);
        // Flush now: a later insert must see this change, for example an archived name becoming free again.
        plans.saveAndFlush(entity);
    }

    @Override
    public Optional<Plan> findById(PlanId id) {
        return plans.findById(id.value()).map(PlanJpaEntity::toDomain);
    }

    @Override
    public CursorPage<Plan> list(@Nullable PlanStatus status, @Nullable PlanId startingAfter, int limit) {
        UUID after = startingAfter == null ? BEFORE_FIRST : startingAfter.value();
        // One row more than asked for shows whether another page follows.
        Limit fetch = Limit.of(limit + 1);
        List<PlanJpaEntity> rows = status == null
                ? plans.findByIdGreaterThanOrderById(after, fetch)
                : plans.findByStatusAndIdGreaterThanOrderById(status, after, fetch);
        List<Plan> page = rows.stream().limit(limit).map(PlanJpaEntity::toDomain).toList();
        return new CursorPage<>(page, rows.size() > limit);
    }
}

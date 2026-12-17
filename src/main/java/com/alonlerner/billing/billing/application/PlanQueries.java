package com.alonlerner.billing.billing.application;

import com.alonlerner.billing.billing.domain.Plan;
import com.alonlerner.billing.billing.domain.PlanId;
import com.alonlerner.billing.billing.domain.PlanStatus;
import com.alonlerner.billing.billing.port.PlanRepository;
import com.alonlerner.billing.shared.CursorPage;
import com.alonlerner.billing.shared.DomainValidationException;
import com.alonlerner.billing.shared.NotFoundException;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional(readOnly = true)
public class PlanQueries {

    private static final int MAX_PAGE_SIZE = 100;

    private final PlanRepository plans;

    public PlanQueries(PlanRepository plans) {
        this.plans = plans;
    }

    public Plan get(PlanId id) {
        return plans.findById(id).orElseThrow(() -> notFound(id));
    }

    /** Lists plans in creation order. See {@link PlanRepository#list} for the parameters. */
    public CursorPage<Plan> list(@Nullable PlanStatus status, @Nullable PlanId startingAfter, int limit) {
        if (limit < 1 || limit > MAX_PAGE_SIZE) {
            throw new DomainValidationException("page.invalid_limit",
                    "Limit must be between 1 and " + MAX_PAGE_SIZE);
        }
        return plans.list(status, startingAfter, limit);
    }

    static NotFoundException notFound(PlanId id) {
        return new NotFoundException("plan.not_found", "Plan not found: " + id.value());
    }
}

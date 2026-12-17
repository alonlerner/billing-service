package com.alonlerner.billing.billing.application;

import com.alonlerner.billing.billing.domain.Plan;
import com.alonlerner.billing.billing.domain.PlanId;
import com.alonlerner.billing.billing.port.PlanRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class ArchivePlan {

    private final PlanRepository plans;

    public ArchivePlan(PlanRepository plans) {
        this.plans = plans;
    }

    @Transactional
    public Plan archive(PlanId id) {
        Plan plan = plans.findById(id).orElseThrow(() -> PlanQueries.notFound(id));
        plan.archive();
        plans.update(plan);
        return plan;
    }
}

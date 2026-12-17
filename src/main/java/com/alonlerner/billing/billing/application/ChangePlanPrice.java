package com.alonlerner.billing.billing.application;

import com.alonlerner.billing.billing.domain.Plan;
import com.alonlerner.billing.billing.domain.PlanId;
import com.alonlerner.billing.billing.port.PlanRepository;
import com.alonlerner.billing.shared.IdGenerator;
import com.alonlerner.billing.shared.Money;
import java.time.Clock;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class ChangePlanPrice {

    private final PlanRepository plans;
    private final IdGenerator ids;
    private final Clock clock;

    public ChangePlanPrice(PlanRepository plans, IdGenerator ids, Clock clock) {
        this.plans = plans;
        this.ids = ids;
        this.clock = clock;
    }

    /** Archives the plan and adds its successor in one transaction, and returns the successor. */
    @Transactional
    public Plan changePrice(PlanId id, Money newPrice) {
        Plan plan = plans.findById(id).orElseThrow(() -> PlanQueries.notFound(id));
        Plan successor = plan.changePrice(ids, clock, newPrice);
        // This order matters: until the old plan is stored as archived, its name is taken.
        plans.update(plan);
        plans.add(successor);
        return successor;
    }
}

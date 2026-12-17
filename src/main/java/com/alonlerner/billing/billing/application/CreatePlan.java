package com.alonlerner.billing.billing.application;

import com.alonlerner.billing.billing.domain.BillingInterval;
import com.alonlerner.billing.billing.domain.Plan;
import com.alonlerner.billing.billing.port.PlanRepository;
import com.alonlerner.billing.shared.IdGenerator;
import com.alonlerner.billing.shared.Money;
import java.time.Clock;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class CreatePlan {

    private final PlanRepository plans;
    private final IdGenerator ids;
    private final Clock clock;

    public CreatePlan(PlanRepository plans, IdGenerator ids, Clock clock) {
        this.plans = plans;
        this.ids = ids;
        this.clock = clock;
    }

    /** A taken name is not checked here: the repository reports it when the database rejects the insert. */
    @Transactional
    public Plan create(String name, Money price, BillingInterval interval) {
        Plan plan = Plan.create(ids, clock, name, price, interval);
        plans.add(plan);
        return plan;
    }
}

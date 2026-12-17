package com.alonlerner.billing.billing.adapter.in.web;

import com.alonlerner.billing.billing.domain.BillingInterval;
import com.alonlerner.billing.billing.domain.Plan;
import com.alonlerner.billing.billing.domain.PlanStatus;
import java.time.Instant;
import java.util.UUID;

record PlanResponse(UUID id, String name, MoneyJson price, BillingInterval interval, PlanStatus status,
        Instant createdAt) {

    static PlanResponse from(Plan plan) {
        return new PlanResponse(plan.id().value(), plan.name(), MoneyJson.from(plan.price()), plan.interval(),
                plan.status(), plan.createdAt());
    }
}

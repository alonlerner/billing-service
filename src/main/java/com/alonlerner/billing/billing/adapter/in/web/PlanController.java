package com.alonlerner.billing.billing.adapter.in.web;

import com.alonlerner.billing.billing.application.CreatePlan;
import com.alonlerner.billing.billing.application.PlanQueries;
import com.alonlerner.billing.billing.domain.BillingInterval;
import com.alonlerner.billing.billing.domain.Plan;
import com.alonlerner.billing.billing.domain.PlanId;
import com.alonlerner.billing.billing.domain.PlanStatus;
import com.alonlerner.billing.shared.Money;
import java.net.URI;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/v1/plans")
class PlanController {

    private final CreatePlan createPlan;
    private final PlanQueries planQueries;

    PlanController(CreatePlan createPlan, PlanQueries planQueries) {
        this.createPlan = createPlan;
        this.planQueries = planQueries;
    }

    @PostMapping
    ResponseEntity<PlanResponse> create(@RequestBody CreatePlanRequest request) {
        // A missing price stays null, so the domain reports it like any other missing field.
        Money price = request.price() == null ? null : request.price().toMoney();
        Plan plan = createPlan.create(request.name(), price, BillingInterval.of(request.interval()));
        URI location = URI.create("/v1/plans/" + plan.id().value());
        return ResponseEntity.created(location).body(PlanResponse.from(plan));
    }

    @GetMapping("/{id}")
    PlanResponse get(@PathVariable UUID id) {
        return PlanResponse.from(planQueries.get(new PlanId(id)));
    }

    @GetMapping
    PageResponse<PlanResponse> list(@RequestParam(required = false) @Nullable PlanStatus status,
            @RequestParam(required = false) @Nullable UUID startingAfter,
            @RequestParam(defaultValue = "20") int limit) {
        PlanId after = startingAfter == null ? null : new PlanId(startingAfter);
        return PageResponse.from(planQueries.list(status, after, limit), PlanResponse::from);
    }
}

package com.alonlerner.billing.billing.adapter.in.web;

import com.alonlerner.billing.billing.application.ArchivePlan;
import com.alonlerner.billing.billing.application.ChangePlanPrice;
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
    private final ArchivePlan archivePlan;
    private final ChangePlanPrice changePlanPrice;

    PlanController(CreatePlan createPlan, PlanQueries planQueries, ArchivePlan archivePlan,
            ChangePlanPrice changePlanPrice) {
        this.createPlan = createPlan;
        this.planQueries = planQueries;
        this.archivePlan = archivePlan;
        this.changePlanPrice = changePlanPrice;
    }

    @PostMapping
    ResponseEntity<PlanResponse> create(@RequestBody CreatePlanRequest request) {
        Plan plan = createPlan.create(request.name(), toMoney(request.price()),
                BillingInterval.of(request.interval()));
        return created(plan);
    }

    @PostMapping("/{id}/archive")
    PlanResponse archive(@PathVariable UUID id) {
        return PlanResponse.from(archivePlan.archive(new PlanId(id)));
    }

    /** Answers 201 with the successor plan. The plan in the path is archived. */
    @PostMapping("/{id}/change-price")
    ResponseEntity<PlanResponse> changePrice(@PathVariable UUID id, @RequestBody ChangePlanPriceRequest request) {
        return created(changePlanPrice.changePrice(new PlanId(id), toMoney(request.price())));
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

    /** A missing price stays null, so the domain reports it like any other missing field. */
    private static @Nullable Money toMoney(@Nullable MoneyJson price) {
        return price == null ? null : price.toMoney();
    }

    private static ResponseEntity<PlanResponse> created(Plan plan) {
        URI location = URI.create("/v1/plans/" + plan.id().value());
        return ResponseEntity.created(location).body(PlanResponse.from(plan));
    }
}

package com.alonlerner.billing.billing.application;

import com.alonlerner.billing.billing.domain.Plan;
import com.alonlerner.billing.billing.domain.PlanId;
import com.alonlerner.billing.billing.domain.PlanStatus;
import com.alonlerner.billing.billing.port.PlanRepository;
import com.alonlerner.billing.shared.CursorPage;
import com.alonlerner.billing.shared.DuplicateException;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;

/**
 * Enforces the same active-name uniqueness as the database. Stores and returns copies, so a change that is
 * never passed to update is lost, as it would be in the database.
 */
class InMemoryPlanRepository implements PlanRepository {

    /** Keyed by the ID as text, which sorts like the unsigned byte order Postgres uses. */
    private final Map<String, Plan> plans = new TreeMap<>();

    @Override
    public void add(Plan plan) {
        boolean taken = plan.isActive() && plans.values().stream()
                .anyMatch(other -> other.isActive() && other.name().equalsIgnoreCase(plan.name()));
        if (taken) {
            throw new DuplicateException("plan.name_taken", "An active plan already uses this name: " + plan.name());
        }
        plans.put(key(plan.id()), copy(plan));
    }

    @Override
    public void update(Plan plan) {
        if (!plans.containsKey(key(plan.id()))) {
            throw new IllegalStateException("Cannot update a plan that was never added: " + plan.id().value());
        }
        plans.put(key(plan.id()), copy(plan));
    }

    @Override
    public Optional<Plan> findById(PlanId id) {
        return Optional.ofNullable(plans.get(key(id))).map(InMemoryPlanRepository::copy);
    }

    @Override
    public CursorPage<Plan> list(PlanStatus status, PlanId startingAfter, int limit) {
        List<Plan> matching = plans.values().stream()
                .filter(plan -> status == null || plan.status() == status)
                .filter(plan -> startingAfter == null || key(plan.id()).compareTo(key(startingAfter)) > 0)
                .map(InMemoryPlanRepository::copy)
                .toList();
        return new CursorPage<>(matching.stream().limit(limit).toList(), matching.size() > limit);
    }

    private static String key(PlanId id) {
        return id.value().toString();
    }

    private static Plan copy(Plan plan) {
        return Plan.restore(plan.id(), plan.name(), plan.price(), plan.interval(), plan.status(), plan.createdAt());
    }
}

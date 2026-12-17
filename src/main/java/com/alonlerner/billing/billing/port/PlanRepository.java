package com.alonlerner.billing.billing.port;

import com.alonlerner.billing.billing.domain.Plan;
import com.alonlerner.billing.billing.domain.PlanId;
import com.alonlerner.billing.billing.domain.PlanStatus;
import com.alonlerner.billing.shared.CursorPage;
import com.alonlerner.billing.shared.DuplicateException;
import java.util.Optional;
import org.jspecify.annotations.Nullable;

public interface PlanRepository {

    /**
     * Saves a new plan.
     *
     * @throws DuplicateException with code {@code plan.name_taken} if an active plan already uses the name,
     *         ignoring case
     */
    void add(Plan plan);

    /**
     * Saves the status of a stored plan, the only part that can change. Load the plan and update it in the same
     * transaction: the write then fails if another transaction changed the plan in between.
     */
    void update(Plan plan);

    Optional<Plan> findById(PlanId id);

    /**
     * Lists plans in ID order, which is creation order.
     *
     * @param status only plans with this status, or null for all
     * @param startingAfter the last ID of the previous page, or null for the first page
     * @param limit the page size, at least 1
     */
    CursorPage<Plan> list(@Nullable PlanStatus status, @Nullable PlanId startingAfter, int limit);
}

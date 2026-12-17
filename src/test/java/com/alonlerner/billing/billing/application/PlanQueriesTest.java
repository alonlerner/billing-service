package com.alonlerner.billing.billing.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.alonlerner.billing.billing.domain.BillingInterval;
import com.alonlerner.billing.billing.domain.Plan;
import com.alonlerner.billing.billing.domain.PlanId;
import com.alonlerner.billing.billing.domain.PlanStatus;
import com.alonlerner.billing.shared.CursorPage;
import com.alonlerner.billing.shared.DomainValidationException;
import com.alonlerner.billing.shared.FakeIdGenerator;
import com.alonlerner.billing.shared.Money;
import com.alonlerner.billing.shared.NotFoundException;
import java.time.Clock;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class PlanQueriesTest {

    private final InMemoryPlanRepository plans = new InMemoryPlanRepository();
    private final PlanQueries queries = new PlanQueries(plans);
    private final FakeIdGenerator ids = new FakeIdGenerator();

    @Test
    void returnsAStoredPlan() {
        Plan plan = add("Pro");

        assertThat(queries.get(plan.id())).isEqualTo(plan);
    }

    @Test
    void reportsAnUnknownPlan() {
        PlanId unknown = new PlanId(ids.newId());

        assertThatThrownBy(() -> queries.get(unknown))
                .isInstanceOfSatisfying(NotFoundException.class,
                        e -> assertThat(e.code()).isEqualTo("plan.not_found"));
    }

    @Test
    void listsAPageAfterTheCursor() {
        Plan one = add("One");
        Plan two = add("Two");
        add("Three");

        CursorPage<Plan> page = queries.list(PlanStatus.ACTIVE, one.id(), 1);

        assertThat(page.items()).containsExactly(two);
        assertThat(page.hasMore()).isTrue();
    }

    @ParameterizedTest
    @ValueSource(ints = {1, 100})
    void acceptsLimitsFrom1To100(int limit) {
        assertThat(queries.list(null, null, limit).items()).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(ints = {-1, 0, 101})
    void rejectsOtherLimits(int limit) {
        assertThatThrownBy(() -> queries.list(null, null, limit))
                .isInstanceOfSatisfying(DomainValidationException.class,
                        e -> assertThat(e.code()).isEqualTo("page.invalid_limit"));
    }

    private Plan add(String name) {
        Plan plan = Plan.create(ids, Clock.systemUTC(), name, Money.of("12", "USD"), BillingInterval.MONTH);
        plans.add(plan);
        return plan;
    }
}

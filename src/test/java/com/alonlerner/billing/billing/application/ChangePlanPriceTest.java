package com.alonlerner.billing.billing.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.alonlerner.billing.billing.domain.BillingInterval;
import com.alonlerner.billing.billing.domain.Plan;
import com.alonlerner.billing.billing.domain.PlanId;
import com.alonlerner.billing.billing.domain.PlanStatus;
import com.alonlerner.billing.shared.DomainException;
import com.alonlerner.billing.shared.FakeIdGenerator;
import com.alonlerner.billing.shared.Money;
import java.time.Clock;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.Test;

class ChangePlanPriceTest {

    private static final Money NEW_PRICE = Money.of("15", "USD");

    private final InMemoryPlanRepository plans = new InMemoryPlanRepository();
    private final FakeIdGenerator ids = new FakeIdGenerator();
    private final ChangePlanPrice changePlanPrice = new ChangePlanPrice(plans, ids, Clock.systemUTC());

    @Test
    void storesTheArchivedPlanAndItsSuccessor() {
        Plan old = add("Pro");

        Plan successor = changePlanPrice.changePrice(old.id(), NEW_PRICE);

        assertThat(plans.findById(old.id()).orElseThrow().status()).isEqualTo(PlanStatus.ARCHIVED);
        assertThat(plans.findById(successor.id())).hasValueSatisfying(stored -> {
            assertThat(stored.price()).isEqualTo(NEW_PRICE);
            assertThat(stored.isActive()).isTrue();
        });
    }

    @Test
    void changesNothingWhenRejected() {
        Plan plan = add("Pro");

        assertRejected(() -> changePlanPrice.changePrice(plan.id(), plan.price()), "plan.price_unchanged");

        assertThat(plans.list(null, null, 10).items()).containsExactly(plan);
        assertThat(plans.findById(plan.id()).orElseThrow().isActive()).isTrue();
    }

    @Test
    void reportsAnUnknownPlan() {
        assertRejected(() -> changePlanPrice.changePrice(new PlanId(ids.newId()), NEW_PRICE), "plan.not_found");
    }

    private Plan add(String name) {
        Plan plan = Plan.create(ids, Clock.systemUTC(), name, Money.of("12", "USD"), BillingInterval.MONTH);
        plans.add(plan);
        return plan;
    }

    private static void assertRejected(ThrowingCallable call, String code) {
        assertThatThrownBy(call)
                .isInstanceOfSatisfying(DomainException.class, e -> assertThat(e.code()).isEqualTo(code));
    }
}

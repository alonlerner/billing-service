package com.alonlerner.billing.billing.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.alonlerner.billing.billing.domain.BillingInterval;
import com.alonlerner.billing.billing.domain.Plan;
import com.alonlerner.billing.shared.DomainException;
import com.alonlerner.billing.shared.FakeIdGenerator;
import com.alonlerner.billing.shared.Money;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.Test;

class CreatePlanTest {

    private static final Instant NOW = Instant.parse("2026-01-31T10:15:30Z");
    private static final Money PRICE = Money.of("12", "USD");

    private final InMemoryPlanRepository plans = new InMemoryPlanRepository();
    private final CreatePlan createPlan =
            new CreatePlan(plans, new FakeIdGenerator(), Clock.fixed(NOW, ZoneOffset.UTC));

    @Test
    void savesTheNewPlan() {
        Plan plan = createPlan.create("Pro", PRICE, BillingInterval.MONTH);

        assertThat(plan.createdAt()).isEqualTo(NOW);
        assertThat(plans.findById(plan.id())).contains(plan);
    }

    @Test
    void rejectsTheNameOfAnActivePlan() {
        createPlan.create("Pro", PRICE, BillingInterval.MONTH);

        assertRejected(() -> createPlan.create("PRO", PRICE, BillingInterval.YEAR), "plan.name_taken");
    }

    @Test
    void savesNothingWhenTheInputIsInvalid() {
        assertRejected(() -> createPlan.create("Pro", Money.of("-1", "USD"), BillingInterval.MONTH),
                "plan.price_negative");

        assertThat(plans.list(null, null, 10).items()).isEmpty();
    }

    private static void assertRejected(ThrowingCallable call, String code) {
        assertThatThrownBy(call)
                .isInstanceOfSatisfying(DomainException.class, e -> assertThat(e.code()).isEqualTo(code));
    }
}

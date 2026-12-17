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

class ArchivePlanTest {

    private final InMemoryPlanRepository plans = new InMemoryPlanRepository();
    private final ArchivePlan archivePlan = new ArchivePlan(plans);
    private final FakeIdGenerator ids = new FakeIdGenerator();

    @Test
    void storesThePlanAsArchived() {
        Plan plan = Plan.create(ids, Clock.systemUTC(), "Pro", Money.of("12", "USD"), BillingInterval.MONTH);
        plans.add(plan);

        archivePlan.archive(plan.id());

        assertThat(plans.findById(plan.id()).orElseThrow().status()).isEqualTo(PlanStatus.ARCHIVED);
        assertRejected(() -> archivePlan.archive(plan.id()), "plan.already_archived");
    }

    @Test
    void reportsAnUnknownPlan() {
        assertRejected(() -> archivePlan.archive(new PlanId(ids.newId())), "plan.not_found");
    }

    private static void assertRejected(ThrowingCallable call, String code) {
        assertThatThrownBy(call)
                .isInstanceOfSatisfying(DomainException.class, e -> assertThat(e.code()).isEqualTo(code));
    }
}

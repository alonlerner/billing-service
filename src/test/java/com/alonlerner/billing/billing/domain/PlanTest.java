package com.alonlerner.billing.billing.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.alonlerner.billing.shared.DomainValidationException;
import com.alonlerner.billing.shared.FakeIdGenerator;
import com.alonlerner.billing.shared.InvalidStateTransitionException;
import com.alonlerner.billing.shared.Money;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.UUID;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

class PlanTest {

    private static final Instant NOW = Instant.parse("2026-01-31T10:15:30Z");
    private static final Money PRICE = Money.of("12", "USD");

    private final FakeIdGenerator ids = new FakeIdGenerator();
    private final Clock clock = Clock.fixed(NOW, ZoneOffset.UTC);

    @Test
    void createsAnActivePlan() {
        Plan plan = create("  Pro  ", PRICE, BillingInterval.MONTH);

        assertThat(plan.id()).isEqualTo(new PlanId(UUID.fromString("00000000-0000-7000-8000-000000000001")));
        assertThat(plan.name()).isEqualTo("Pro");
        assertThat(plan.price()).isEqualTo(PRICE);
        assertThat(plan.interval()).isEqualTo(BillingInterval.MONTH);
        assertThat(plan.status()).isEqualTo(PlanStatus.ACTIVE);
        assertThat(plan.isActive()).isTrue();
        assertThat(plan.createdAt()).isEqualTo(NOW);
    }

    @Test
    void allowsAFreePlan() {
        assertThat(create("Free", Money.of("0", "USD"), BillingInterval.MONTH).price().isZero()).isTrue();
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {"", "   "})
    void requiresAName(String name) {
        assertInvalid(() -> create(name, PRICE, BillingInterval.MONTH), "plan.name_required");
    }

    @ParameterizedTest
    @ValueSource(strings = {"\0", "Pr\0o", "Pr\no", "Pr\177o", "Pr\uD800o", "Pr\uDC00o", "\uDC00\uD800"})
    void rejectsCharactersThatCannotBeStored(String name) {
        assertInvalid(() -> create(name, PRICE, BillingInterval.MONTH), "plan.name_invalid");
    }

    @Test
    void limitsTheNameTo100Characters() {
        assertThat(create(" " + "a".repeat(100) + " ", PRICE, BillingInterval.MONTH).name()).hasSize(100);
        assertThat(create("🚀".repeat(100), PRICE, BillingInterval.MONTH).isActive()).isTrue();
        assertInvalid(() -> create("a".repeat(101), PRICE, BillingInterval.MONTH), "plan.name_too_long");
    }

    @Test
    void requiresAPriceThatIsNotNegative() {
        assertInvalid(() -> create("Pro", null, BillingInterval.MONTH), "plan.price_required");
        assertInvalid(() -> create("Pro", Money.of("-0.01", "USD"), BillingInterval.MONTH), "plan.price_negative");
    }

    @Test
    void requiresAnInterval() {
        assertInvalid(() -> create("Pro", PRICE, null), "plan.interval_required");
    }

    @Test
    void archivesAnActivePlan() {
        Plan plan = create("Pro", PRICE, BillingInterval.MONTH);

        plan.archive();

        assertThat(plan.status()).isEqualTo(PlanStatus.ARCHIVED);
        assertThat(plan.isActive()).isFalse();
    }

    @Test
    void cannotArchiveTwice() {
        Plan plan = create("Pro", PRICE, BillingInterval.MONTH);
        plan.archive();

        assertThatThrownBy(plan::archive)
                .isInstanceOfSatisfying(InvalidStateTransitionException.class,
                        e -> assertThat(e.code()).isEqualTo("plan.already_archived"));
        assertThat(plan.status()).isEqualTo(PlanStatus.ARCHIVED);
    }

    @Test
    void changingThePriceArchivesThePlanAndReturnsItsSuccessor() {
        Plan plan = create("Pro", PRICE, BillingInterval.YEAR);

        Plan successor = plan.changePrice(ids, clock, Money.of("15", "EUR"));

        assertThat(plan.status()).isEqualTo(PlanStatus.ARCHIVED);
        assertThat(plan.price()).isEqualTo(PRICE);
        assertThat(successor.id()).isNotEqualTo(plan.id());
        assertThat(successor.name()).isEqualTo("Pro");
        assertThat(successor.price()).isEqualTo(Money.of("15", "EUR"));
        assertThat(successor.interval()).isEqualTo(BillingInterval.YEAR);
        assertThat(successor.isActive()).isTrue();
    }

    @Test
    void rejectsAnUnchangedPrice() {
        Plan plan = create("Pro", PRICE, BillingInterval.MONTH);

        assertInvalid(() -> plan.changePrice(ids, clock, Money.of("12.00", "USD")), "plan.price_unchanged");
        assertThat(plan.isActive()).isTrue();
    }

    @Test
    void staysActiveWhenTheNewPriceIsInvalid() {
        Plan plan = create("Pro", PRICE, BillingInterval.MONTH);

        assertInvalid(() -> plan.changePrice(ids, clock, null), "plan.price_required");
        assertInvalid(() -> plan.changePrice(ids, clock, Money.of("-1", "USD")), "plan.price_negative");
        assertThat(plan.isActive()).isTrue();
    }

    @Test
    void cannotChangeThePriceOfAnArchivedPlan() {
        Plan plan = create("Pro", PRICE, BillingInterval.MONTH);
        plan.archive();

        assertThatThrownBy(() -> plan.changePrice(ids, clock, Money.of("15", "USD")))
                .isInstanceOfSatisfying(InvalidStateTransitionException.class,
                        e -> assertThat(e.code()).isEqualTo("plan.already_archived"));
    }

    @Test
    void restoresAStoredPlanAsGiven() {
        PlanId id = new PlanId(ids.newId());

        Plan plan = Plan.restore(id, "Pro", PRICE, BillingInterval.YEAR, PlanStatus.ARCHIVED, NOW);

        assertThat(plan.id()).isEqualTo(id);
        assertThat(plan.name()).isEqualTo("Pro");
        assertThat(plan.price()).isEqualTo(PRICE);
        assertThat(plan.interval()).isEqualTo(BillingInterval.YEAR);
        assertThat(plan.status()).isEqualTo(PlanStatus.ARCHIVED);
        assertThat(plan.createdAt()).isEqualTo(NOW);
    }

    @Test
    void isIdentifiedByItsId() {
        Plan first = create("Pro", PRICE, BillingInterval.MONTH);
        Plan second = create("Pro", PRICE, BillingInterval.MONTH);
        Plan sameIdAsFirst = Plan.create(new FakeIdGenerator(), clock, "Team", PRICE, BillingInterval.YEAR);

        assertThat(first).isNotEqualTo(second);
        assertThat(first).isEqualTo(sameIdAsFirst).hasSameHashCodeAs(sameIdAsFirst);
    }

    private Plan create(String name, Money price, BillingInterval interval) {
        return Plan.create(ids, clock, name, price, interval);
    }

    private static void assertInvalid(ThrowingCallable call, String code) {
        assertThatThrownBy(call)
                .isInstanceOfSatisfying(DomainValidationException.class,
                        e -> assertThat(e.code()).isEqualTo(code));
    }
}

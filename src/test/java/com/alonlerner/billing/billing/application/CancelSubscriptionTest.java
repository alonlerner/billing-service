package com.alonlerner.billing.billing.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.alonlerner.billing.MutableClock;
import com.alonlerner.billing.billing.domain.BillingInterval;
import com.alonlerner.billing.billing.domain.CancelTiming;
import com.alonlerner.billing.billing.domain.Plan;
import com.alonlerner.billing.billing.domain.Subscription;
import com.alonlerner.billing.billing.domain.SubscriptionId;
import com.alonlerner.billing.billing.domain.SubscriptionStatus;
import com.alonlerner.billing.payments.PaymentMethodId;
import com.alonlerner.billing.shared.CustomerId;
import com.alonlerner.billing.shared.FakeIdGenerator;
import com.alonlerner.billing.shared.InvalidStateTransitionException;
import com.alonlerner.billing.shared.Money;
import com.alonlerner.billing.shared.NotFoundException;
import java.time.Instant;
import java.util.function.Consumer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

class CancelSubscriptionTest {

    private static final Instant SIGNUP = Instant.parse("2027-01-31T10:15:30Z");
    private static final Instant PERIOD_END = Instant.parse("2027-02-28T10:15:30Z");
    private static final Instant LATER = Instant.parse("2027-02-10T08:00:00Z");

    private final FakeIdGenerator ids = new FakeIdGenerator();
    private final MutableClock clock = new MutableClock(SIGNUP);
    private final InMemorySubscriptionRepository subscriptions = new InMemorySubscriptionRepository();
    private final CancelSubscription useCase = new CancelSubscription(subscriptions, clock);

    @Test
    void cancelsNowAndSavesWhen() {
        Subscription subscription = stored(SubscriptionStatus.ACTIVE);
        clock.set(LATER);

        Subscription result = useCase.cancel(subscription.id(), CancelTiming.NOW);

        assertThat(result.status()).isEqualTo(SubscriptionStatus.CANCELED);
        assertThat(reload(subscription).status()).isEqualTo(SubscriptionStatus.CANCELED);
        assertThat(reload(subscription).canceledAt()).isEqualTo(LATER);
    }

    @Test
    void schedulesACancellationForThePeriodEnd() {
        Subscription subscription = stored(SubscriptionStatus.ACTIVE);

        Subscription result = useCase.cancel(subscription.id(), CancelTiming.PERIOD_END);

        assertThat(result.isCancelAtPeriodEnd()).isTrue();
        assertThat(reload(subscription).isCancelAtPeriodEnd()).isTrue();
        assertThat(reload(subscription).status()).isEqualTo(SubscriptionStatus.ACTIVE);
    }

    @Test
    void cancelsNowEvenWithACancellationScheduled() {
        Subscription subscription = stored(SubscriptionStatus.ACTIVE);
        useCase.cancel(subscription.id(), CancelTiming.PERIOD_END);

        useCase.cancel(subscription.id(), CancelTiming.NOW);

        assertThat(reload(subscription).status()).isEqualTo(SubscriptionStatus.CANCELED);
        assertThat(reload(subscription).isCancelAtPeriodEnd()).isFalse();
    }

    @Test
    void undoesAScheduledCancellation() {
        Subscription subscription = stored(SubscriptionStatus.ACTIVE);
        useCase.cancel(subscription.id(), CancelTiming.PERIOD_END);

        Subscription result = useCase.undoCancel(subscription.id());

        assertThat(result.isCancelAtPeriodEnd()).isFalse();
        assertThat(reload(subscription).isCancelAtPeriodEnd()).isFalse();
    }

    @ParameterizedTest
    @EnumSource(mode = EnumSource.Mode.EXCLUDE, names = "ACTIVE")
    void changesOnlyAnActiveSubscription(SubscriptionStatus status) {
        Subscription subscription = stored(status);

        assertRefused(subscription, id -> useCase.cancel(id, CancelTiming.NOW), "subscription.not_active");
        assertRefused(subscription, id -> useCase.cancel(id, CancelTiming.PERIOD_END), "subscription.not_active");
        assertRefused(subscription, useCase::undoCancel, "subscription.not_active");
    }

    @Test
    void refusesASecondSchedule() {
        Subscription subscription = stored(SubscriptionStatus.ACTIVE);
        useCase.cancel(subscription.id(), CancelTiming.PERIOD_END);

        assertRefused(subscription, id -> useCase.cancel(id, CancelTiming.PERIOD_END),
                "subscription.cancel_already_scheduled");
    }

    @Test
    void hasNothingToUndoWithoutASchedule() {
        Subscription subscription = stored(SubscriptionStatus.ACTIVE);

        assertRefused(subscription, useCase::undoCancel, "subscription.cancel_not_scheduled");
    }

    @Test
    void refusesToUndoOnceThePeriodHasEnded() {
        Subscription subscription = stored(SubscriptionStatus.ACTIVE);
        useCase.cancel(subscription.id(), CancelTiming.PERIOD_END);
        clock.set(PERIOD_END);

        assertRefused(subscription, useCase::undoCancel, "subscription.period_ended");
    }

    @Test
    void reportsAnUnknownSubscription() {
        SubscriptionId unknown = new SubscriptionId(ids.newId());

        assertThatThrownBy(() -> useCase.cancel(unknown, CancelTiming.NOW))
                .isInstanceOfSatisfying(NotFoundException.class,
                        e -> assertThat(e.code()).isEqualTo("subscription.not_found"));
        assertThatThrownBy(() -> useCase.undoCancel(unknown))
                .isInstanceOfSatisfying(NotFoundException.class,
                        e -> assertThat(e.code()).isEqualTo("subscription.not_found"));
    }

    private Subscription stored(SubscriptionStatus status) {
        Subscription subscription = Subscription.create(ids, clock, new CustomerId(ids.newId()),
                Plan.create(ids, clock, "Pro", Money.of("12", "USD"), BillingInterval.MONTH),
                new PaymentMethodId(ids.newId()));
        switch (status) {
            case INCOMPLETE -> { }
            case INCOMPLETE_EXPIRED -> subscription.expire();
            case ACTIVE -> subscription.activate();
            case CANCELED -> {
                subscription.activate();
                subscription.cancelNow(clock);
            }
        }
        subscriptions.add(subscription);
        return subscription;
    }

    private Subscription reload(Subscription subscription) {
        return subscriptions.findById(subscription.id()).orElseThrow();
    }

    private void assertRefused(Subscription subscription, Consumer<SubscriptionId> action, String code) {
        Subscription before = reload(subscription);

        assertThatThrownBy(() -> action.accept(subscription.id()))
                .isInstanceOfSatisfying(InvalidStateTransitionException.class,
                        e -> assertThat(e.code()).isEqualTo(code));

        assertThat(reload(subscription).status()).isEqualTo(before.status());
        assertThat(reload(subscription).isCancelAtPeriodEnd()).isEqualTo(before.isCancelAtPeriodEnd());
    }
}

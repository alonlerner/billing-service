package com.alonlerner.billing.billing.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.alonlerner.billing.MutableClock;
import com.alonlerner.billing.payments.PaymentMethodId;
import com.alonlerner.billing.shared.CustomerId;
import com.alonlerner.billing.shared.DomainException;
import com.alonlerner.billing.shared.DomainValidationException;
import com.alonlerner.billing.shared.FakeIdGenerator;
import com.alonlerner.billing.shared.InvalidStateTransitionException;
import com.alonlerner.billing.shared.Money;
import java.time.Instant;
import java.util.UUID;
import java.util.function.Consumer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

class SubscriptionTest {

    private static final Instant SIGNUP = Instant.parse("2027-01-31T10:15:30Z");
    private static final Instant PERIOD_END = Instant.parse("2027-02-28T10:15:30Z");

    private final FakeIdGenerator ids = new FakeIdGenerator();
    private final MutableClock clock = new MutableClock(SIGNUP);
    private final CustomerId customerId = new CustomerId(UUID.fromString("00000000-0000-7000-8000-0000000000c1"));
    private final PaymentMethodId cardId =
            new PaymentMethodId(UUID.fromString("00000000-0000-7000-8000-0000000000a1"));
    private final Plan plan = Plan.create(ids, clock, "Pro", Money.of("12.00", "USD"), BillingInterval.MONTH);

    @Test
    void startsIncompleteInItsFirstPeriodAnchoredNow() {
        Subscription subscription = subscribe();

        assertThat(subscription.id()).isNotNull();
        assertThat(subscription.customerId()).isEqualTo(customerId);
        assertThat(subscription.planId()).isEqualTo(plan.id());
        assertThat(subscription.paymentMethodId()).isEqualTo(cardId);
        assertThat(subscription.interval()).isEqualTo(BillingInterval.MONTH);
        assertThat(subscription.status()).isEqualTo(SubscriptionStatus.INCOMPLETE);
        assertThat(subscription.anchor()).isEqualTo(SIGNUP);
        assertThat(subscription.createdAt()).isEqualTo(SIGNUP);
        assertThat(subscription.periodNumber()).isEqualTo(1);
        assertThat(subscription.currentPeriod()).isEqualTo(new BillingPeriod(SIGNUP, PERIOD_END));
        assertThat(subscription.isCancelAtPeriodEnd()).isFalse();
        assertThat(subscription.canceledAt()).isNull();
    }

    @Test
    void cannotSubscribeToAnArchivedPlan() {
        plan.archive();

        assertRejected(this::subscribe, InvalidStateTransitionException.class, "subscription.plan_archived");
    }

    @Test
    void requiresACustomerAPlanAndACard() {
        assertRejected(() -> Subscription.create(ids, clock, null, plan, cardId),
                DomainValidationException.class, "subscription.customer_required");
        assertRejected(() -> Subscription.create(ids, clock, customerId, null, cardId),
                DomainValidationException.class, "subscription.plan_required");
        assertRejected(() -> Subscription.create(ids, clock, customerId, plan, null),
                DomainValidationException.class, "subscription.payment_method_required");
    }

    @Test
    void activatesAfterTheFirstCharge() {
        Subscription subscription = subscribe();

        subscription.activate();

        assertThat(subscription.status()).isEqualTo(SubscriptionStatus.ACTIVE);
    }

    @Test
    void expiresWhenTheFirstChargeFails() {
        Subscription subscription = subscribe();

        subscription.expire();

        assertThat(subscription.status()).isEqualTo(SubscriptionStatus.INCOMPLETE_EXPIRED);
    }

    @ParameterizedTest
    @EnumSource(mode = EnumSource.Mode.EXCLUDE, names = "INCOMPLETE")
    void onlyAnIncompleteSubscriptionActivatesOrExpires(SubscriptionStatus status) {
        assertTransitionRejected(status, Subscription::activate, "subscription.not_incomplete");
        assertTransitionRejected(status, Subscription::expire, "subscription.not_incomplete");
    }

    @ParameterizedTest
    @EnumSource(mode = EnumSource.Mode.EXCLUDE, names = "ACTIVE")
    void onlyAnActiveSubscriptionCanBeCanceledOrUncanceled(SubscriptionStatus status) {
        assertTransitionRejected(status, s -> s.cancelNow(clock), "subscription.not_active");
        assertTransitionRejected(status, Subscription::cancelAtPeriodEnd, "subscription.not_active");
        assertTransitionRejected(status, s -> s.undoCancel(clock), "subscription.not_active");
    }

    @Test
    void cancelingNowRecordsWhen() {
        Subscription subscription = active();
        Instant later = SIGNUP.plusSeconds(60);
        clock.set(later);

        subscription.cancelNow(clock);

        assertThat(subscription.status()).isEqualTo(SubscriptionStatus.CANCELED);
        assertThat(subscription.canceledAt()).isEqualTo(later);
    }

    @Test
    void cancelingNowReplacesAScheduledCancellation() {
        Subscription subscription = active();
        subscription.cancelAtPeriodEnd();

        subscription.cancelNow(clock);

        assertThat(subscription.status()).isEqualTo(SubscriptionStatus.CANCELED);
        assertThat(subscription.isCancelAtPeriodEnd()).isFalse();
    }

    @Test
    void cancelingAtPeriodEndKeepsItActive() {
        Subscription subscription = active();

        subscription.cancelAtPeriodEnd();

        assertThat(subscription.status()).isEqualTo(SubscriptionStatus.ACTIVE);
        assertThat(subscription.isCancelAtPeriodEnd()).isTrue();
        assertThat(subscription.canceledAt()).isNull();
    }

    @Test
    void cannotScheduleACancellationTwice() {
        Subscription subscription = active();
        subscription.cancelAtPeriodEnd();

        assertRejected(subscription::cancelAtPeriodEnd, InvalidStateTransitionException.class,
                "subscription.cancel_already_scheduled");
    }

    @Test
    void aScheduledCancellationCanBeUndoneUntilThePeriodEnds() {
        Subscription subscription = active();
        subscription.cancelAtPeriodEnd();
        clock.set(PERIOD_END.minusNanos(1000));

        subscription.undoCancel(clock);

        assertThat(subscription.isCancelAtPeriodEnd()).isFalse();
    }

    @Test
    void aScheduledCancellationCannotBeUndoneOnceThePeriodHasEnded() {
        Subscription subscription = active();
        subscription.cancelAtPeriodEnd();
        clock.set(PERIOD_END);

        assertRejected(() -> subscription.undoCancel(clock), InvalidStateTransitionException.class,
                "subscription.period_ended");
        assertThat(subscription.isCancelAtPeriodEnd()).isTrue();
    }

    @Test
    void thereIsNothingToUndoWithoutAScheduledCancellation() {
        Subscription subscription = active();

        assertRejected(() -> subscription.undoCancel(clock), InvalidStateTransitionException.class,
                "subscription.cancel_not_scheduled");
    }

    private Subscription subscribe() {
        return Subscription.create(ids, clock, customerId, plan, cardId);
    }

    private Subscription active() {
        Subscription subscription = subscribe();
        subscription.activate();
        return subscription;
    }

    private Subscription in(SubscriptionStatus status) {
        Subscription subscription = subscribe();
        switch (status) {
            case INCOMPLETE -> { }
            case INCOMPLETE_EXPIRED -> subscription.expire();
            case ACTIVE -> subscription.activate();
            case CANCELED -> {
                subscription.activate();
                subscription.cancelNow(clock);
            }
        }
        return subscription;
    }

    private void assertTransitionRejected(SubscriptionStatus status, Consumer<Subscription> transition, String code) {
        Subscription subscription = in(status);

        assertRejected(() -> transition.accept(subscription), InvalidStateTransitionException.class, code);
        assertThat(subscription.status()).isEqualTo(status);
    }

    private static void assertRejected(Runnable action, Class<? extends DomainException> type, String code) {
        assertThatThrownBy(action::run)
                .isInstanceOfSatisfying(type, e -> assertThat(e.code()).isEqualTo(code));
    }
}

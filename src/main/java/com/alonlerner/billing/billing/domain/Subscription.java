package com.alonlerner.billing.billing.domain;

import com.alonlerner.billing.payments.PaymentMethodId;
import com.alonlerner.billing.shared.CustomerId;
import com.alonlerner.billing.shared.DomainValidationException;
import com.alonlerner.billing.shared.IdGenerator;
import com.alonlerner.billing.shared.InvalidStateTransitionException;
import java.time.Clock;
import java.time.Instant;

/**
 * A customer's subscription to a plan, charged to one card. It starts INCOMPLETE and becomes ACTIVE once the first
 * charge succeeds. Billing periods are counted from the anchor, the moment of signup.
 */
public final class Subscription {

    private final SubscriptionId id;
    private final CustomerId customerId;
    private final PlanId planId;
    private final PaymentMethodId paymentMethodId;
    private final BillingInterval interval;
    private final Instant anchor;
    private final int periodNumber;
    private final BillingPeriod currentPeriod;
    private final Instant createdAt;
    private SubscriptionStatus status;
    private boolean cancelAtPeriodEnd;
    private Instant canceledAt;

    private Subscription(SubscriptionId id, CustomerId customerId, PlanId planId, PaymentMethodId paymentMethodId,
            BillingInterval interval, Instant anchor, int periodNumber, BillingPeriod currentPeriod,
            SubscriptionStatus status, boolean cancelAtPeriodEnd, Instant canceledAt, Instant createdAt) {
        this.id = id;
        this.customerId = customerId;
        this.planId = planId;
        this.paymentMethodId = paymentMethodId;
        this.interval = interval;
        this.anchor = anchor;
        this.periodNumber = periodNumber;
        this.currentPeriod = currentPeriod;
        this.status = status;
        this.cancelAtPeriodEnd = cancelAtPeriodEnd;
        this.canceledAt = canceledAt;
        this.createdAt = createdAt;
    }

    /**
     * A new INCOMPLETE subscription in its first period, anchored now. The caller has already confirmed that the
     * customer exists and that the card is theirs.
     */
    public static Subscription create(IdGenerator ids, Clock clock, CustomerId customerId, Plan plan,
            PaymentMethodId paymentMethodId) {
        if (customerId == null) {
            throw new DomainValidationException("subscription.customer_required", "Customer is required");
        }
        if (plan == null) {
            throw new DomainValidationException("subscription.plan_required", "Plan is required");
        }
        if (paymentMethodId == null) {
            throw new DomainValidationException("subscription.payment_method_required", "Payment method is required");
        }
        if (!plan.isActive()) {
            throw new InvalidStateTransitionException("subscription.plan_archived",
                    "Plan is archived and takes no new subscriptions: " + plan.name());
        }
        Instant now = clock.instant();
        return new Subscription(new SubscriptionId(ids.newId()), customerId, plan.id(), paymentMethodId,
                plan.interval(), now, 1, BillingPeriod.of(now, plan.interval(), 1), SubscriptionStatus.INCOMPLETE,
                false, null, now);
    }

    /** Rebuilds a stored subscription as it was saved. No validation. */
    public static Subscription restore(SubscriptionId id, CustomerId customerId, PlanId planId,
            PaymentMethodId paymentMethodId, BillingInterval interval, Instant anchor, int periodNumber,
            BillingPeriod currentPeriod, SubscriptionStatus status, boolean cancelAtPeriodEnd, Instant canceledAt,
            Instant createdAt) {
        return new Subscription(id, customerId, planId, paymentMethodId, interval, anchor, periodNumber,
                currentPeriod, status, cancelAtPeriodEnd, canceledAt, createdAt);
    }

    /** The first charge succeeded. */
    public void activate() {
        require(SubscriptionStatus.INCOMPLETE, "subscription.not_incomplete");
        status = SubscriptionStatus.ACTIVE;
    }

    /** The first charge failed. */
    public void expire() {
        require(SubscriptionStatus.INCOMPLETE, "subscription.not_incomplete");
        status = SubscriptionStatus.INCOMPLETE_EXPIRED;
    }

    public void cancelNow(Clock clock) {
        require(SubscriptionStatus.ACTIVE, "subscription.not_active");
        status = SubscriptionStatus.CANCELED;
        cancelAtPeriodEnd = false;
        canceledAt = clock.instant();
    }

    /** Stays ACTIVE until the current period ends. */
    public void cancelAtPeriodEnd() {
        require(SubscriptionStatus.ACTIVE, "subscription.not_active");
        if (cancelAtPeriodEnd) {
            throw new InvalidStateTransitionException("subscription.cancel_already_scheduled",
                    "Subscription is already set to cancel at the period end");
        }
        cancelAtPeriodEnd = true;
    }

    /** Withdraws a cancellation at period end, allowed only until the period ends. */
    public void undoCancel(Clock clock) {
        require(SubscriptionStatus.ACTIVE, "subscription.not_active");
        if (!cancelAtPeriodEnd) {
            throw new InvalidStateTransitionException("subscription.cancel_not_scheduled",
                    "Subscription is not set to cancel at the period end");
        }
        if (!clock.instant().isBefore(currentPeriod.end())) {
            throw new InvalidStateTransitionException("subscription.period_ended",
                    "The period has ended, so the cancellation can no longer be undone");
        }
        cancelAtPeriodEnd = false;
    }

    public SubscriptionId id() {
        return id;
    }

    public CustomerId customerId() {
        return customerId;
    }

    public PlanId planId() {
        return planId;
    }

    public PaymentMethodId paymentMethodId() {
        return paymentMethodId;
    }

    public BillingInterval interval() {
        return interval;
    }

    public Instant anchor() {
        return anchor;
    }

    public int periodNumber() {
        return periodNumber;
    }

    public BillingPeriod currentPeriod() {
        return currentPeriod;
    }

    public SubscriptionStatus status() {
        return status;
    }

    public boolean isCancelAtPeriodEnd() {
        return cancelAtPeriodEnd;
    }

    /** When the status became CANCELED, or null. */
    public Instant canceledAt() {
        return canceledAt;
    }

    public Instant createdAt() {
        return createdAt;
    }

    @Override
    public boolean equals(Object other) {
        return other instanceof Subscription subscription && id.equals(subscription.id);
    }

    @Override
    public int hashCode() {
        return id.hashCode();
    }

    private void require(SubscriptionStatus required, String code) {
        if (status != required) {
            throw new InvalidStateTransitionException(code,
                    "Subscription is " + status + ", but must be " + required);
        }
    }
}

package com.alonlerner.billing.billing.application;

import com.alonlerner.billing.billing.domain.Subscription;
import com.alonlerner.billing.billing.domain.SubscriptionId;
import com.alonlerner.billing.billing.domain.SubscriptionStatus;
import com.alonlerner.billing.billing.port.SubscriptionRepository;
import com.alonlerner.billing.shared.DuplicateException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** Allows one live subscription per customer, as the database does. Stores and returns copies. */
class InMemorySubscriptionRepository implements SubscriptionRepository {

    private final Map<SubscriptionId, Subscription> subscriptions = new LinkedHashMap<>();

    @Override
    public void add(Subscription subscription) {
        boolean taken = subscriptions.values().stream().anyMatch(other -> isLive(other)
                && other.customerId().equals(subscription.customerId()));
        if (taken && isLive(subscription)) {
            throw new DuplicateException("subscription.already_live", "The customer already has a subscription");
        }
        subscriptions.put(subscription.id(), copy(subscription));
    }

    @Override
    public void update(Subscription subscription) {
        if (!subscriptions.containsKey(subscription.id())) {
            throw new IllegalStateException("Cannot update a subscription that was never added");
        }
        subscriptions.put(subscription.id(), copy(subscription));
    }

    @Override
    public Optional<Subscription> findById(SubscriptionId id) {
        return Optional.ofNullable(subscriptions.get(id)).map(InMemorySubscriptionRepository::copy);
    }

    List<Subscription> all() {
        return new ArrayList<>(subscriptions.values());
    }

    private static boolean isLive(Subscription subscription) {
        return subscription.status() == SubscriptionStatus.INCOMPLETE
                || subscription.status() == SubscriptionStatus.ACTIVE;
    }

    private static Subscription copy(Subscription s) {
        return Subscription.restore(s.id(), s.customerId(), s.planId(), s.paymentMethodId(), s.interval(), s.anchor(),
                s.periodNumber(), s.currentPeriod(), s.status(), s.isCancelAtPeriodEnd(), s.canceledAt(),
                s.createdAt());
    }
}

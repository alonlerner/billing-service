package com.alonlerner.billing.billing.application;

import com.alonlerner.billing.billing.domain.CancelTiming;
import com.alonlerner.billing.billing.domain.Subscription;
import com.alonlerner.billing.billing.domain.SubscriptionId;
import com.alonlerner.billing.billing.port.SubscriptionRepository;
import com.alonlerner.billing.shared.InvalidStateTransitionException;
import com.alonlerner.billing.shared.NotFoundException;
import java.time.Clock;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Cancels a subscription, or withdraws a scheduled cancellation. Invoices are untouched: in stage 1 an active
 * subscription has no open invoice.
 */
@Service
@Transactional
public class CancelSubscription {

    private final SubscriptionRepository subscriptions;
    private final Clock clock;

    public CancelSubscription(SubscriptionRepository subscriptions, Clock clock) {
        this.subscriptions = subscriptions;
        this.clock = clock;
    }

    /**
     * @throws NotFoundException with code {@code subscription.not_found}
     * @throws InvalidStateTransitionException with code {@code subscription.not_active} or
     *         {@code subscription.cancel_already_scheduled}
     */
    public Subscription cancel(SubscriptionId id, CancelTiming timing) {
        Subscription subscription = load(id);
        switch (timing) {
            case NOW -> subscription.cancelNow(clock);
            case PERIOD_END -> subscription.cancelAtPeriodEnd();
        }
        subscriptions.update(subscription);
        return subscription;
    }

    /**
     * @throws NotFoundException with code {@code subscription.not_found}
     * @throws InvalidStateTransitionException with code {@code subscription.not_active},
     *         {@code subscription.cancel_not_scheduled} or {@code subscription.period_ended}
     */
    public Subscription undoCancel(SubscriptionId id) {
        Subscription subscription = load(id);
        subscription.undoCancel(clock);
        subscriptions.update(subscription);
        return subscription;
    }

    private Subscription load(SubscriptionId id) {
        return subscriptions.findById(id).orElseThrow(() -> SubscriptionQueries.notFound(id));
    }
}

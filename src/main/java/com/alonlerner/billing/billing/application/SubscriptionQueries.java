package com.alonlerner.billing.billing.application;

import com.alonlerner.billing.billing.domain.Subscription;
import com.alonlerner.billing.billing.domain.SubscriptionId;
import com.alonlerner.billing.billing.port.SubscriptionRepository;
import com.alonlerner.billing.shared.NotFoundException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional(readOnly = true)
public class SubscriptionQueries {

    private final SubscriptionRepository subscriptions;

    public SubscriptionQueries(SubscriptionRepository subscriptions) {
        this.subscriptions = subscriptions;
    }

    public Subscription get(SubscriptionId id) {
        return subscriptions.findById(id).orElseThrow(() -> notFound(id));
    }

    static NotFoundException notFound(SubscriptionId id) {
        return new NotFoundException("subscription.not_found", "Subscription not found: " + id.value());
    }
}

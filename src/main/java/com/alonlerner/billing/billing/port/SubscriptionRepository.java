package com.alonlerner.billing.billing.port;

import com.alonlerner.billing.billing.domain.Subscription;
import com.alonlerner.billing.billing.domain.SubscriptionId;
import com.alonlerner.billing.shared.DuplicateException;
import java.util.Optional;

public interface SubscriptionRepository {

    /**
     * Saves a new subscription.
     *
     * @throws DuplicateException with code {@code subscription.already_live} if the customer already has an
     *         incomplete or active subscription
     */
    void add(Subscription subscription);

    /**
     * Saves the status and cancellation of a stored subscription, the only parts that can change. Load it and update
     * it in the same transaction: the write then fails if another transaction changed it in between.
     */
    void update(Subscription subscription);

    Optional<Subscription> findById(SubscriptionId id);
}

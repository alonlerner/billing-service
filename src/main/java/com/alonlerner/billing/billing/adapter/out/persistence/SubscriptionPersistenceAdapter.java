package com.alonlerner.billing.billing.adapter.out.persistence;

import com.alonlerner.billing.billing.domain.Subscription;
import com.alonlerner.billing.billing.domain.SubscriptionId;
import com.alonlerner.billing.billing.port.SubscriptionRepository;
import com.alonlerner.billing.platform.persistence.ConstraintViolations;
import com.alonlerner.billing.shared.DuplicateException;
import java.util.Optional;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Component;

@Component
class SubscriptionPersistenceAdapter implements SubscriptionRepository {

    private static final String ONE_LIVE_PER_CUSTOMER = "uq_subscriptions_live_customer";

    private final SubscriptionJpaRepository subscriptions;

    SubscriptionPersistenceAdapter(SubscriptionJpaRepository subscriptions) {
        this.subscriptions = subscriptions;
    }

    @Override
    public void add(Subscription subscription) {
        try {
            // Flush now, so a second live subscription fails here and can be translated, not later at commit.
            subscriptions.saveAndFlush(SubscriptionJpaEntity.fromDomain(subscription));
        } catch (DataIntegrityViolationException e) {
            if (ConstraintViolations.violates(e, ONE_LIVE_PER_CUSTOMER)) {
                throw new DuplicateException("subscription.already_live",
                        "The customer already has a subscription");
            }
            throw e;
        }
    }

    @Override
    public void update(Subscription subscription) {
        // Within the caller's transaction this is the entity loaded earlier, with the version read then.
        SubscriptionJpaEntity entity = subscriptions.findById(subscription.id().value()).orElseThrow(
                () -> new IllegalStateException(
                        "Cannot update a subscription that was never added: " + subscription.id().value()));
        entity.apply(subscription);
        // Flush now: a later insert must see this change, for example a canceled subscription no longer being live.
        subscriptions.saveAndFlush(entity);
    }

    @Override
    public Optional<Subscription> findById(SubscriptionId id) {
        return subscriptions.findById(id.value()).map(SubscriptionJpaEntity::toDomain);
    }
}

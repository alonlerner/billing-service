package com.alonlerner.billing.billing.adapter.in.web;

import com.alonlerner.billing.billing.domain.Subscription;
import com.alonlerner.billing.billing.domain.SubscriptionStatus;
import java.time.Instant;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

record SubscriptionResponse(UUID id, UUID customerId, UUID planId, UUID paymentMethodId, SubscriptionStatus status,
        PeriodJson currentPeriod, boolean cancelAtPeriodEnd, @Nullable Instant canceledAt, Instant createdAt) {

    static SubscriptionResponse from(Subscription subscription) {
        return new SubscriptionResponse(subscription.id().value(), subscription.customerId().value(),
                subscription.planId().value(), subscription.paymentMethodId().value(), subscription.status(),
                PeriodJson.from(subscription.currentPeriod()),
                subscription.isCancelAtPeriodEnd(), subscription.canceledAt(), subscription.createdAt());
    }
}

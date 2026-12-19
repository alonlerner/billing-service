package com.alonlerner.billing.billing.domain;

import com.alonlerner.billing.shared.DomainValidationException;
import java.util.UUID;

public record SubscriptionId(UUID value) {

    public SubscriptionId {
        if (value == null) {
            throw new DomainValidationException("subscription.id_required", "Subscription ID is required");
        }
    }
}

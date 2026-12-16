package com.alonlerner.billing.billing.domain;

import com.alonlerner.billing.shared.DomainValidationException;
import java.util.UUID;

public record PlanId(UUID value) {

    public PlanId {
        if (value == null) {
            throw new DomainValidationException("plan.id_required", "Plan ID is required");
        }
    }
}

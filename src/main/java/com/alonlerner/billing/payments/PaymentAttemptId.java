package com.alonlerner.billing.payments;

import com.alonlerner.billing.shared.DomainValidationException;
import java.util.UUID;

/** Part of the payments API: a charge result names the attempt that was made. */
public record PaymentAttemptId(UUID value) {

    public PaymentAttemptId {
        if (value == null) {
            throw new DomainValidationException("payment.attempt_id_required", "Payment attempt ID is required");
        }
    }
}

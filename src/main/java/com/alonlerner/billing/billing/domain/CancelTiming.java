package com.alonlerner.billing.billing.domain;

import com.alonlerner.billing.shared.DomainValidationException;

/** When a cancellation takes effect. */
public enum CancelTiming {
    /** Access ends at once, with no refund (D62). */
    NOW,
    PERIOD_END;

    /** Reads a timing as written by a client. The match is exact. */
    public static CancelTiming of(String value) {
        if (value == null) {
            throw new DomainValidationException("subscription.cancel_when_required",
                    "Say when to cancel: NOW or PERIOD_END");
        }
        for (CancelTiming timing : values()) {
            if (timing.name().equals(value)) {
                return timing;
            }
        }
        throw new DomainValidationException("subscription.cancel_when_invalid",
                "Cancel time must be NOW or PERIOD_END");
    }
}

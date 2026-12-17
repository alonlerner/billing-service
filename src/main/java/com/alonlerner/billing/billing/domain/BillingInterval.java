package com.alonlerner.billing.billing.domain;

import com.alonlerner.billing.shared.DomainValidationException;

/** How often a plan is billed. */
public enum BillingInterval {
    MONTH,
    YEAR;

    /** Reads an interval as written by a client. The match is exact. */
    public static BillingInterval of(String value) {
        if (value == null) {
            throw new DomainValidationException("plan.interval_required", "Billing interval is required");
        }
        for (BillingInterval interval : values()) {
            if (interval.name().equals(value)) {
                return interval;
            }
        }
        throw new DomainValidationException("plan.interval_invalid", "Billing interval must be MONTH or YEAR");
    }
}

package com.alonlerner.billing.billing.domain;

import com.alonlerner.billing.shared.DomainValidationException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;

/** One billing period, from {@code start} (included) to {@code end} (excluded). */
public record BillingPeriod(Instant start, Instant end) {

    public BillingPeriod {
        if (start == null || end == null) {
            throw new DomainValidationException("billing_period.bounds_required", "Period start and end are required");
        }
        if (!end.isAfter(start)) {
            throw new DomainValidationException("billing_period.end_not_after_start",
                    "Period end must be after its start");
        }
    }

    /**
     * Period {@code number} of a subscription anchored at {@code anchor}, counting from 1. Both ends are computed
     * from the anchor in UTC, never from the previous period, so a month end that had to be shortened (Jan 31 to
     * Feb 28) does not carry over to later periods.
     */
    public static BillingPeriod of(Instant anchor, BillingInterval interval, int number) {
        if (anchor == null) {
            throw new DomainValidationException("billing_period.anchor_required", "Billing anchor is required");
        }
        if (interval == null) {
            throw new DomainValidationException("billing_period.interval_required", "Billing interval is required");
        }
        if (number < 1) {
            throw new DomainValidationException("billing_period.number_invalid",
                    "Period number must be at least 1: " + number);
        }
        OffsetDateTime anchorUtc = anchor.atOffset(ZoneOffset.UTC);
        return new BillingPeriod(boundary(anchorUtc, interval, number - 1L), boundary(anchorUtc, interval, number));
    }

    private static Instant boundary(OffsetDateTime anchor, BillingInterval interval, long intervals) {
        return switch (interval) {
            case MONTH -> anchor.plusMonths(intervals).toInstant();
            case YEAR -> anchor.plusYears(intervals).toInstant();
        };
    }
}

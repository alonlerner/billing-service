package com.alonlerner.billing.billing.adapter.in.web;

import com.alonlerner.billing.billing.domain.BillingPeriod;
import java.time.Instant;

/** A billing period, from {@code start} (included) to {@code end} (excluded). */
record PeriodJson(Instant start, Instant end) {

    static PeriodJson from(BillingPeriod period) {
        return new PeriodJson(period.start(), period.end());
    }
}

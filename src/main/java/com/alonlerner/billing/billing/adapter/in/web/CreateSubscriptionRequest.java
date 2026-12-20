package com.alonlerner.billing.billing.adapter.in.web;

import java.util.UUID;
import org.jspecify.annotations.Nullable;

/** A missing ID stays null, so the ID type reports it like any other missing field. */
record CreateSubscriptionRequest(@Nullable UUID customerId, @Nullable UUID planId, @Nullable UUID paymentMethodId) {
}

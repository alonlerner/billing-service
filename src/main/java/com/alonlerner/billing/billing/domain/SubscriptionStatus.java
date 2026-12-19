package com.alonlerner.billing.billing.domain;

/** PAST_DUE arrives with dunning (stage 2). */
public enum SubscriptionStatus {
    /** Saved, first charge not yet confirmed. */
    INCOMPLETE,
    /** The first charge failed. Final. */
    INCOMPLETE_EXPIRED,
    ACTIVE,
    /** Final. */
    CANCELED
}

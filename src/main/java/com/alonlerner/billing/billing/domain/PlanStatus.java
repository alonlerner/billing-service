package com.alonlerner.billing.billing.domain;

/** An archived plan takes no new signups; existing subscriptions continue. */
public enum PlanStatus {
    ACTIVE,
    ARCHIVED
}

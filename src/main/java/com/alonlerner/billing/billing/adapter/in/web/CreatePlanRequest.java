package com.alonlerner.billing.billing.adapter.in.web;

/** Unvalidated input: the domain decides what is acceptable. */
record CreatePlanRequest(String name, MoneyJson price, String interval) {
}

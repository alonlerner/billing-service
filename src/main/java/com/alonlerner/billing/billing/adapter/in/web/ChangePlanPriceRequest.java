package com.alonlerner.billing.billing.adapter.in.web;

/** Unvalidated input: the domain decides what is acceptable. */
record ChangePlanPriceRequest(MoneyJson price) {
}

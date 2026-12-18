package com.alonlerner.billing.billing.adapter.in.web;

/** A one-time token from the payment provider, never card details. */
record AddPaymentMethodRequest(String token) {
}

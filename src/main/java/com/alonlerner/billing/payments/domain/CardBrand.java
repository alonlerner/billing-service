package com.alonlerner.billing.payments.domain;

/** The card network, as the payment provider reports it. OTHER covers every network not listed. */
public enum CardBrand {
    VISA,
    MASTERCARD,
    AMEX,
    OTHER
}

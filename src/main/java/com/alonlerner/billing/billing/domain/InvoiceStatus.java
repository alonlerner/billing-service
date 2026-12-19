package com.alonlerner.billing.billing.domain;

public enum InvoiceStatus {
    /** Issued and waiting for payment. */
    OPEN,
    /** Final. */
    PAID,
    /** Canceled without payment. Final. */
    VOID
}

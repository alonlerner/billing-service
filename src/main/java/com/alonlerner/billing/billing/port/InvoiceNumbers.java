package com.alonlerner.billing.billing.port;

public interface InvoiceNumbers {

    /**
     * Takes the next invoice number. A number is never handed out twice, so one taken by a transaction that rolls
     * back leaves a gap.
     */
    long next();
}

package com.alonlerner.billing.payments.port;

/** The provider did not answer in time, so the money may or may not have moved. */
public class ProviderTimeoutException extends RuntimeException {

    public ProviderTimeoutException(String message) {
        super(message);
    }
}

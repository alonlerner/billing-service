package com.alonlerner.billing.shared;

/** A broken domain rule. The code is stable and safe to expose to API clients; the message may change. */
public abstract class DomainException extends RuntimeException {

    private final String code;

    protected DomainException(String code, String message) {
        super(message);
        this.code = code;
    }

    public String code() {
        return code;
    }
}

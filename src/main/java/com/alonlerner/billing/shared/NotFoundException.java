package com.alonlerner.billing.shared;

/** The object an operation refers to does not exist. */
public class NotFoundException extends DomainException {

    public NotFoundException(String code, String message) {
        super(code, message);
    }
}

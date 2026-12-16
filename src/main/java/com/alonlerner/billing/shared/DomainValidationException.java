package com.alonlerner.billing.shared;

/** A value that the domain does not accept. */
public class DomainValidationException extends DomainException {

    public DomainValidationException(String code, String message) {
        super(code, message);
    }
}

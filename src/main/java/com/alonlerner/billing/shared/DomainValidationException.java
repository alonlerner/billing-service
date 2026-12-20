package com.alonlerner.billing.shared;

import java.util.Map;

/** A value that the domain does not accept. */
public class DomainValidationException extends DomainException {

    public DomainValidationException(String code, String message) {
        super(code, message);
    }

    public DomainValidationException(String code, String message, Map<String, Object> details) {
        super(code, message, details);
    }
}

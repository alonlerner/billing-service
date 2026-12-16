package com.alonlerner.billing.shared;

/** An operation that the object's current state does not allow. */
public class InvalidStateTransitionException extends DomainException {

    public InvalidStateTransitionException(String code, String message) {
        super(code, message);
    }
}

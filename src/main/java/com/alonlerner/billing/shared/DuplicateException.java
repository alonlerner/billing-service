package com.alonlerner.billing.shared;

/**
 * A value that must be unique is already taken. Thrown after the database rejects the write, because only a
 * unique index can guarantee uniqueness under concurrency.
 */
public class DuplicateException extends DomainException {

    public DuplicateException(String code, String message) {
        super(code, message);
    }
}

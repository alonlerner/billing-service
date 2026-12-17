package com.alonlerner.billing.platform.persistence;

import org.hibernate.exception.ConstraintViolationException;
import org.springframework.dao.DataIntegrityViolationException;

/** Tells which database constraint a failed write broke, so adapters can turn it into a domain error. */
public final class ConstraintViolations {

    private ConstraintViolations() {
    }

    /** True if the write failed on the constraint or unique index with this name. */
    public static boolean violates(DataIntegrityViolationException exception, String constraintName) {
        for (Throwable cause = exception; cause != null; cause = cause.getCause()) {
            if (cause instanceof ConstraintViolationException violation) {
                return constraintName.equalsIgnoreCase(violation.getConstraintName());
            }
        }
        return false;
    }
}

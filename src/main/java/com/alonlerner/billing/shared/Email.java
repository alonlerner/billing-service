package com.alonlerner.billing.shared;

import java.util.Locale;

/**
 * An email address, stored trimmed and lowercased. The check is deliberately basic, not full RFC 5322:
 * only sending a message proves that an address works.
 */
public record Email(String value) {

    /** The practical limit from RFC 5321. */
    private static final int MAX_LENGTH = 254;

    public Email {
        if (value == null || value.isBlank()) {
            throw new DomainValidationException("email.required", "Email is required");
        }
        value = value.strip().toLowerCase(Locale.ROOT);
        if (value.length() > MAX_LENGTH) {
            throw new DomainValidationException("email.too_long",
                    "Email is longer than " + MAX_LENGTH + " characters");
        }
        if (!isWellFormed(value)) {
            throw new DomainValidationException("email.invalid", "Email is not valid");
        }
    }

    public static Email of(String raw) {
        return new Email(raw);
    }

    @Override
    public String toString() {
        return value;
    }

    private static boolean isWellFormed(String value) {
        if (value.codePoints().anyMatch(c -> Character.isWhitespace(c) || Character.isSpaceChar(c)
                || Character.isISOControl(c) || Character.getType(c) == Character.SURROGATE)) {
            return false;
        }
        int at = value.indexOf('@');
        if (at <= 0 || at != value.lastIndexOf('@')) {
            return false;
        }
        String domain = value.substring(at + 1);
        return domain.contains(".") && !domain.startsWith(".") && !domain.endsWith(".");
    }
}

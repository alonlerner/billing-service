package com.alonlerner.billing.billing.domain;

import com.alonlerner.billing.shared.CustomerId;
import com.alonlerner.billing.shared.DomainValidationException;
import com.alonlerner.billing.shared.Email;
import com.alonlerner.billing.shared.IdGenerator;
import java.time.Clock;
import java.time.Instant;

/** A customer who can subscribe to plans. Only one customer may use an email, which the database enforces. */
public final class Customer {

    private static final int MAX_NAME_LENGTH = 200;

    private final CustomerId id;
    private final String name;
    private final Email email;
    private final Instant createdAt;

    private Customer(CustomerId id, String name, Email email, Instant createdAt) {
        this.id = id;
        this.name = name;
        this.email = email;
        this.createdAt = createdAt;
    }

    public static Customer create(IdGenerator ids, Clock clock, String name, Email email) {
        String validName = validName(name);
        if (email == null) {
            throw new DomainValidationException("customer.email_required", "Customer email is required");
        }
        return new Customer(new CustomerId(ids.newId()), validName, email, clock.instant());
    }

    /** Rebuilds a stored customer as it was saved. No validation: the values passed it on creation. */
    public static Customer restore(CustomerId id, String name, Email email, Instant createdAt) {
        return new Customer(id, name, email, createdAt);
    }

    public CustomerId id() {
        return id;
    }

    public String name() {
        return name;
    }

    public Email email() {
        return email;
    }

    public Instant createdAt() {
        return createdAt;
    }

    @Override
    public boolean equals(Object other) {
        return other instanceof Customer customer && id.equals(customer.id);
    }

    @Override
    public int hashCode() {
        return id.hashCode();
    }

    private static String validName(String name) {
        if (name == null || name.isBlank()) {
            throw new DomainValidationException("customer.name_required", "Customer name is required");
        }
        String stripped = name.strip();
        // Postgres cannot store NUL or half of a surrogate pair, and no name needs a control character.
        // codePoints() joins whole pairs, so only an unpaired half has the SURROGATE type.
        if (stripped.codePoints()
                .anyMatch(c -> Character.isISOControl(c) || Character.getType(c) == Character.SURROGATE)) {
            throw new DomainValidationException("customer.name_invalid", "Customer name contains invalid characters");
        }
        // Count code points, as VARCHAR(200) does, not UTF-16 units.
        if (stripped.codePointCount(0, stripped.length()) > MAX_NAME_LENGTH) {
            throw new DomainValidationException("customer.name_too_long",
                    "Customer name is longer than " + MAX_NAME_LENGTH + " characters");
        }
        return stripped;
    }
}

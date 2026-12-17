package com.alonlerner.billing.billing.domain;

import com.alonlerner.billing.shared.DomainValidationException;
import com.alonlerner.billing.shared.IdGenerator;
import com.alonlerner.billing.shared.InvalidStateTransitionException;
import com.alonlerner.billing.shared.Money;
import java.time.Clock;
import java.time.Instant;

/**
 * A plan customers subscribe to. Name, price and interval never change: a price change archives this plan
 * and creates a new one. Only one active plan may use a name, which the database enforces.
 */
public final class Plan {

    private static final int MAX_NAME_LENGTH = 100;

    private final PlanId id;
    private final String name;
    private final Money price;
    private final BillingInterval interval;
    private final Instant createdAt;
    private PlanStatus status;

    private Plan(PlanId id, String name, Money price, BillingInterval interval, PlanStatus status, Instant createdAt) {
        this.id = id;
        this.name = name;
        this.price = price;
        this.interval = interval;
        this.status = status;
        this.createdAt = createdAt;
    }

    /** Creates a new active plan. A zero price makes a free plan. */
    public static Plan create(IdGenerator ids, Clock clock, String name, Money price, BillingInterval interval) {
        String validName = validName(name);
        if (price == null) {
            throw new DomainValidationException("plan.price_required", "Plan price is required");
        }
        if (price.isNegative()) {
            throw new DomainValidationException("plan.price_negative", "Plan price cannot be negative: " + price);
        }
        if (interval == null) {
            throw new DomainValidationException("plan.interval_required", "Billing interval is required");
        }
        return new Plan(new PlanId(ids.newId()), validName, price, interval, PlanStatus.ACTIVE, clock.instant());
    }

    /** Rebuilds a stored plan as it was saved. No validation: the values passed it on creation. */
    public static Plan restore(PlanId id, String name, Money price, BillingInterval interval, PlanStatus status,
            Instant createdAt) {
        return new Plan(id, name, price, interval, status, createdAt);
    }

    public void archive() {
        requireActive();
        status = PlanStatus.ARCHIVED;
    }

    /**
     * Changes the price by archiving this plan and returning its successor, which has the same name and interval.
     * The currency may change. Store this plan before the successor: only one active plan may use a name.
     */
    public Plan changePrice(IdGenerator ids, Clock clock, Money newPrice) {
        requireActive();
        if (price.equals(newPrice)) {
            throw new DomainValidationException("plan.price_unchanged", "Plan already has this price: " + price);
        }
        // Create the successor first, so an invalid price leaves this plan active.
        Plan successor = create(ids, clock, name, newPrice, interval);
        archive();
        return successor;
    }

    public PlanId id() {
        return id;
    }

    public String name() {
        return name;
    }

    public Money price() {
        return price;
    }

    public BillingInterval interval() {
        return interval;
    }

    public PlanStatus status() {
        return status;
    }

    public Instant createdAt() {
        return createdAt;
    }

    public boolean isActive() {
        return status == PlanStatus.ACTIVE;
    }

    @Override
    public boolean equals(Object other) {
        return other instanceof Plan plan && id.equals(plan.id);
    }

    @Override
    public int hashCode() {
        return id.hashCode();
    }

    private void requireActive() {
        if (status == PlanStatus.ARCHIVED) {
            throw new InvalidStateTransitionException("plan.already_archived", "Plan is already archived: " + name);
        }
    }

    private static String validName(String name) {
        if (name == null || name.isBlank()) {
            throw new DomainValidationException("plan.name_required", "Plan name is required");
        }
        String stripped = name.strip();
        // Postgres cannot store NUL or half of a surrogate pair, and no name needs a control character.
        // codePoints() joins whole pairs, so only an unpaired half has the SURROGATE type.
        if (stripped.codePoints()
                .anyMatch(c -> Character.isISOControl(c) || Character.getType(c) == Character.SURROGATE)) {
            throw new DomainValidationException("plan.name_invalid", "Plan name contains invalid characters");
        }
        // Count code points, as VARCHAR(100) does, not UTF-16 units.
        if (stripped.codePointCount(0, stripped.length()) > MAX_NAME_LENGTH) {
            throw new DomainValidationException("plan.name_too_long",
                    "Plan name is longer than " + MAX_NAME_LENGTH + " characters");
        }
        return stripped;
    }
}

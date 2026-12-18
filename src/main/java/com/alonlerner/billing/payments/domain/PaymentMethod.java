package com.alonlerner.billing.payments.domain;

import com.alonlerner.billing.payments.PaymentMethodId;
import com.alonlerner.billing.shared.CustomerId;
import com.alonlerner.billing.shared.DomainValidationException;
import com.alonlerner.billing.shared.IdGenerator;
import java.time.Clock;
import java.time.Instant;
import java.time.YearMonth;
import java.time.ZoneOffset;

/**
 * A customer's card, held as the payment provider's token. Never a card number: only the last 4 digits, the
 * brand and the expiry month are kept, for display. A subscription refers to the card it charges by its ID.
 */
public final class PaymentMethod {

    private static final int MAX_TOKEN_LENGTH = 255;
    /** Real cards run 3 to 10 years. The limit keeps absurd years, which the database can't store, out. */
    private static final int MAX_YEARS_AHEAD = 20;

    private final PaymentMethodId id;
    private final CustomerId customerId;
    private final String token;
    private final CardBrand brand;
    private final String last4;
    private final YearMonth expiry;
    private final Instant createdAt;

    private PaymentMethod(PaymentMethodId id, CustomerId customerId, String token, CardBrand brand, String last4,
            YearMonth expiry, Instant createdAt) {
        this.id = id;
        this.customerId = customerId;
        this.token = token;
        this.brand = brand;
        this.last4 = last4;
        this.expiry = expiry;
        this.createdAt = createdAt;
    }

    /**
     * A new card for the customer. The customer is not checked here: payments never calls billing, so billing
     * confirms the customer exists before asking for a card to be added.
     */
    public static PaymentMethod create(IdGenerator ids, Clock clock, CustomerId customerId, String token,
            CardBrand brand, String last4, YearMonth expiry) {
        if (customerId == null) {
            throw new DomainValidationException("payment_method.customer_required", "Customer is required");
        }
        validateToken(token);
        if (brand == null) {
            throw new DomainValidationException("payment_method.brand_required", "Card brand is required");
        }
        validateLast4(last4);
        Instant now = clock.instant();
        validateExpiry(expiry, now);
        return new PaymentMethod(new PaymentMethodId(ids.newId()), customerId, token, brand, last4, expiry, now);
    }

    /**
     * Rebuilds a stored card as it was saved. No validation: the values passed it on creation, and a card that
     * has expired since then is still loaded.
     */
    public static PaymentMethod restore(PaymentMethodId id, CustomerId customerId, String token, CardBrand brand,
            String last4, YearMonth expiry, Instant createdAt) {
        return new PaymentMethod(id, customerId, token, brand, last4, expiry, createdAt);
    }

    public PaymentMethodId id() {
        return id;
    }

    public CustomerId customerId() {
        return customerId;
    }

    public String token() {
        return token;
    }

    public CardBrand brand() {
        return brand;
    }

    public String last4() {
        return last4;
    }

    /** The last month the card can be charged in; it is valid until that month ends, in UTC. */
    public YearMonth expiry() {
        return expiry;
    }

    public Instant createdAt() {
        return createdAt;
    }

    @Override
    public boolean equals(Object other) {
        return other instanceof PaymentMethod paymentMethod && id.equals(paymentMethod.id);
    }

    @Override
    public int hashCode() {
        return id.hashCode();
    }

    /** The token is opaque, but it is printable ASCII with no spaces, as provider tokens are. Not trimmed. */
    private static void validateToken(String token) {
        if (token == null || token.isBlank()) {
            throw new DomainValidationException("payment_method.token_required", "Card token is required");
        }
        if (token.length() > MAX_TOKEN_LENGTH) {
            throw new DomainValidationException("payment_method.token_too_long",
                    "Card token is longer than " + MAX_TOKEN_LENGTH + " characters");
        }
        if (!token.chars().allMatch(c -> c >= '!' && c <= '~')) {
            throw new DomainValidationException("payment_method.token_invalid",
                    "Card token contains invalid characters");
        }
    }

    private static void validateLast4(String last4) {
        if (last4 == null) {
            throw new DomainValidationException("payment_method.last4_required", "Last 4 card digits are required");
        }
        if (last4.length() != 4 || !last4.chars().allMatch(c -> c >= '0' && c <= '9')) {
            throw new DomainValidationException("payment_method.last4_invalid",
                    "Last 4 card digits must be exactly 4 digits");
        }
    }

    private static void validateExpiry(YearMonth expiry, Instant now) {
        if (expiry == null) {
            throw new DomainValidationException("payment_method.expiry_required", "Card expiry is required");
        }
        YearMonth thisMonth = YearMonth.from(now.atOffset(ZoneOffset.UTC));
        if (expiry.isBefore(thisMonth)) {
            throw new DomainValidationException("payment_method.expired", "Card has expired");
        }
        if (expiry.isAfter(thisMonth.plusYears(MAX_YEARS_AHEAD))) {
            throw new DomainValidationException("payment_method.expiry_too_far",
                    "Card expiry is more than " + MAX_YEARS_AHEAD + " years ahead");
        }
    }
}

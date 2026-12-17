package com.alonlerner.billing.shared;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Currency;
import java.util.Set;

/**
 * An amount in a supported currency, always held at the currency's scale so that equals works.
 * Negative amounts are allowed; callers that need a non-negative value enforce that themselves.
 */
public record Money(BigDecimal amount, Currency currency) {

    /** The rounding rule for any calculation that produces more decimals than the currency has. */
    public static final RoundingMode ROUNDING = RoundingMode.HALF_UP;

    public static final Set<Currency> SUPPORTED_CURRENCIES = Set.of(
            Currency.getInstance("USD"), Currency.getInstance("EUR"), Currency.getInstance("ILS"));

    /** Exclusive bound on the absolute amount, so every value fits NUMERIC(12,2). */
    private static final BigDecimal LIMIT = BigDecimal.TEN.pow(10);

    /** No realistic amount is longer as text, and parsing gets slower as the text grows. */
    private static final int MAX_TEXT_LENGTH = 32;

    public Money {
        if (amount == null) {
            throw new DomainValidationException("money.amount_required", "Amount is required");
        }
        if (currency == null) {
            throw new DomainValidationException("money.currency_required", "Currency is required");
        }
        if (!SUPPORTED_CURRENCIES.contains(currency)) {
            throw unsupportedCurrency(currency.getCurrencyCode());
        }
        if (amount.abs().compareTo(LIMIT) >= 0) {
            throw new DomainValidationException("money.amount_out_of_range", "Amount is too large: " + amount);
        }
        // Count the decimals before rescaling: rescaling a value such as 1E-100000000 takes minutes.
        BigDecimal exact = amount.stripTrailingZeros();
        if (exact.scale() > currency.getDefaultFractionDigits()) {
            throw new DomainValidationException("money.too_many_decimals",
                    "Amount has more decimals than " + currency.getCurrencyCode() + " allows: " + amount);
        }
        amount = exact.setScale(currency.getDefaultFractionDigits());
    }

    public static Money of(BigDecimal amount, Currency currency) {
        return new Money(amount, currency);
    }

    public static Money of(String amount, String currencyCode) {
        return new Money(parseAmount(amount), parseCurrency(currencyCode));
    }

    public static Money zero(Currency currency) {
        return new Money(BigDecimal.ZERO, currency);
    }

    public Money plus(Money other) {
        requireSameCurrency(other);
        return new Money(amount.add(other.amount), currency);
    }

    public Money minus(Money other) {
        requireSameCurrency(other);
        return new Money(amount.subtract(other.amount), currency);
    }

    public boolean isZero() {
        return amount.signum() == 0;
    }

    public boolean isNegative() {
        return amount.signum() < 0;
    }

    @Override
    public String toString() {
        return amount.toPlainString() + " " + currency.getCurrencyCode();
    }

    private void requireSameCurrency(Money other) {
        if (other == null) {
            throw new DomainValidationException("money.amount_required", "Amount is required");
        }
        if (!currency.equals(other.currency)) {
            throw new DomainValidationException("money.currency_mismatch",
                    "Cannot combine " + currency.getCurrencyCode() + " with " + other.currency.getCurrencyCode());
        }
    }

    private static BigDecimal parseAmount(String amount) {
        if (amount == null) {
            throw new DomainValidationException("money.amount_required", "Amount is required");
        }
        if (amount.length() > MAX_TEXT_LENGTH) {
            throw new DomainValidationException("money.invalid_amount",
                    "Amount is longer than " + MAX_TEXT_LENGTH + " characters");
        }
        try {
            return new BigDecimal(amount);
        } catch (NumberFormatException e) {
            throw new DomainValidationException("money.invalid_amount", "Amount is not a number: " + amount);
        }
    }

    private static Currency parseCurrency(String currencyCode) {
        if (currencyCode == null) {
            throw new DomainValidationException("money.currency_required", "Currency is required");
        }
        try {
            return Currency.getInstance(currencyCode);
        } catch (IllegalArgumentException e) {
            throw unsupportedCurrency(currencyCode);
        }
    }

    private static DomainValidationException unsupportedCurrency(String currencyCode) {
        return new DomainValidationException("money.unsupported_currency", "Unsupported currency: " + currencyCode);
    }
}

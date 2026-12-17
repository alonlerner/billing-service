package com.alonlerner.billing.shared;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;

import java.math.BigDecimal;
import java.time.Duration;
import java.util.Currency;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class MoneyTest {

    private static final Currency USD = Currency.getInstance("USD");

    @Test
    void setsTheCurrencyScale() {
        assertThat(Money.of("12", "USD").amount()).isEqualTo(new BigDecimal("12.00"));
    }

    @Test
    void equalAmountsWrittenDifferentlyAreEqual() {
        assertThat(Money.of("1.5", "USD"))
                .isEqualTo(Money.of("1.50", "USD"))
                .isEqualTo(Money.of("1.5000", "USD"))
                .hasSameHashCodeAs(Money.of("1.50", "USD"));
    }

    @Test
    void differsByCurrency() {
        assertThat(Money.of("1", "USD")).isNotEqualTo(Money.of("1", "EUR"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"USD", "EUR", "ILS"})
    void acceptsSupportedCurrencies(String code) {
        assertThat(Money.of("1", code).currency().getCurrencyCode()).isEqualTo(code);
    }

    @ParameterizedTest
    @ValueSource(strings = {"GBP", "JPY", "XYZ", "usd", ""})
    void rejectsOtherCurrencies(String code) {
        assertRejected(() -> Money.of("1", code), "money.unsupported_currency");
    }

    @Test
    void rejectsMissingValues() {
        assertRejected(() -> Money.of((BigDecimal) null, USD), "money.amount_required");
        assertRejected(() -> Money.of((String) null, "USD"), "money.amount_required");
        assertRejected(() -> Money.of(BigDecimal.ONE, null), "money.currency_required");
        assertRejected(() -> Money.of("1", null), "money.currency_required");
    }

    @Test
    void rejectsTextThatIsNotANumber() {
        assertRejected(() -> Money.of("twelve", "USD"), "money.invalid_amount");
    }

    @Test
    void rejectsMoreThanTwoDecimalsInsteadOfRounding() {
        assertRejected(() -> Money.of("12.345", "USD"), "money.too_many_decimals");
    }

    /** Rescaling such a value takes minutes, so it must be rejected without doing that. */
    @ParameterizedTest
    @ValueSource(strings = {"1E-100000000", "-1E-100000000"})
    void rejectsATinyExponentQuickly(String amount) {
        assertTimeoutPreemptively(Duration.ofSeconds(5),
                () -> assertRejected(() -> Money.of(amount, "USD"), "money.too_many_decimals"));
    }

    @Test
    void acceptsZeroWrittenWithATinyExponent() {
        assertTimeoutPreemptively(Duration.ofSeconds(5),
                () -> assertThat(Money.of("0E-100000000", "USD")).isEqualTo(Money.zero(USD)));
    }

    @Test
    void rejectsTextLongerThan32Characters() {
        String longest = "1." + "0".repeat(30);

        assertThat(Money.of(longest, "USD")).isEqualTo(Money.of("1", "USD"));
        assertRejected(() -> Money.of(longest + "0", "USD"), "money.invalid_amount");
    }

    @Test
    void acceptsAmountsUpToTheColumnLimit() {
        assertThat(Money.of("9999999999.99", "USD").amount()).isEqualTo(new BigDecimal("9999999999.99"));
        assertThat(Money.of("-9999999999.99", "USD").isNegative()).isTrue();
    }

    @ParameterizedTest
    @ValueSource(strings = {"10000000000", "-10000000000", "1E+1000000"})
    void rejectsAmountsOverTheColumnLimit(String amount) {
        assertRejected(() -> Money.of(amount, "USD"), "money.amount_out_of_range");
    }

    @Test
    void reportsZeroAndNegative() {
        assertThat(Money.zero(USD).isZero()).isTrue();
        assertThat(Money.zero(USD).isNegative()).isFalse();
        assertThat(Money.of("-0.01", "USD").isNegative()).isTrue();
        assertThat(Money.of("0.01", "USD").isZero()).isFalse();
    }

    @Test
    void addsAndSubtractsExactly() {
        assertThat(Money.of("0.10", "USD").plus(Money.of("0.20", "USD"))).isEqualTo(Money.of("0.30", "USD"));
        assertThat(Money.of("1.00", "USD").minus(Money.of("1.01", "USD"))).isEqualTo(Money.of("-0.01", "USD"));
    }

    @Test
    void rejectsArithmeticAcrossCurrencies() {
        Money dollars = Money.of("1", "USD");
        Money euros = Money.of("1", "EUR");

        assertRejected(() -> dollars.plus(euros), "money.currency_mismatch");
        assertRejected(() -> dollars.minus(euros), "money.currency_mismatch");
        assertRejected(() -> dollars.plus(null), "money.amount_required");
    }

    @Test
    void rejectsASumOverTheColumnLimit() {
        Money max = Money.of("9999999999.99", "USD");

        assertRejected(() -> max.plus(Money.of("0.01", "USD")), "money.amount_out_of_range");
    }

    @Test
    void printsAmountAndCurrency() {
        assertThat(Money.of("12", "ILS")).hasToString("12.00 ILS");
    }

    private static void assertRejected(ThrowingCallable call, String code) {
        assertThatThrownBy(call)
                .isInstanceOfSatisfying(DomainValidationException.class,
                        e -> assertThat(e.code()).isEqualTo(code));
    }
}

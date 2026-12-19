package com.alonlerner.billing.payments.adapter.out.provider;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.alonlerner.billing.payments.domain.CardBrand;
import com.alonlerner.billing.payments.port.AttachedCard;
import com.alonlerner.billing.payments.port.ChargeOutcome;
import com.alonlerner.billing.payments.port.ProviderTimeoutException;
import com.alonlerner.billing.shared.DomainValidationException;
import com.alonlerner.billing.shared.FakeIdGenerator;
import com.alonlerner.billing.shared.Money;
import java.time.Clock;
import java.time.Instant;
import java.time.YearMonth;
import java.time.ZoneOffset;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class FakePaymentProviderTest {

    private final FakePaymentProvider provider = new FakePaymentProvider(new FakeIdGenerator(),
            Clock.fixed(Instant.parse("2026-12-18T10:00:00Z"), ZoneOffset.UTC));

    @ParameterizedTest
    @CsvSource({
            "tok_visa,           VISA,       4242, visa",
            "tok_mastercard,     MASTERCARD, 4444, mastercard",
            "tok_amex,           AMEX,       0005, amex",
            "tok_chargeDeclined, VISA,       0341, chargeDeclined",
            "tok_insufficientFunds, VISA,    9995, insufficientFunds",
            "tok_chargeTimeout,  VISA,       0119, chargeTimeout"})
    void attachesTheTestCards(String token, CardBrand brand, String last4, String behavior) {
        AttachedCard card = provider.attach(token);

        assertThat(card.brand()).isEqualTo(brand);
        assertThat(card.last4()).isEqualTo(last4);
        assertThat(card.expiry()).isEqualTo(YearMonth.of(2029, 12));
        assertThat(card.reference()).startsWith("pm_fake_" + behavior + "_");
    }

    @ParameterizedTest
    @CsvSource({"tok_visa", "tok_mastercard", "tok_amex"})
    void chargesTheGoodCards(String token) {
        assertThat(charge(token, "key-1")).isEqualTo(new ChargeOutcome.Succeeded("ch_fake_key-1"));
    }

    @Test
    void answersARepeatedKeyTheSameWay() {
        String card = provider.attach("tok_visa").reference();
        Money amount = Money.of("12", "USD");

        assertThat(provider.charge(card, amount, "key-1")).isEqualTo(provider.charge(card, amount, "key-1"));
        assertThat(provider.charge(card, amount, "key-2")).isNotEqualTo(provider.charge(card, amount, "key-1"));
    }

    @ParameterizedTest
    @CsvSource({
            "tok_chargeDeclined,    card_declined,      false",
            "tok_insufficientFunds, insufficient_funds, true"})
    void declinesTheFailingCards(String token, String code, boolean retryable) {
        assertThat(charge(token, "key-1")).isEqualTo(new ChargeOutcome.Declined(code, retryable));
    }

    @Test
    void timesOutOnTheTimeoutCard() {
        assertThatThrownBy(() -> charge("tok_chargeTimeout", "key-1")).isInstanceOf(ProviderTimeoutException.class);
    }

    @ParameterizedTest
    @CsvSource({"pm_1", "pm_fake_", "pm_fake_visa", "pm_fake_gold_1"})
    void declinesACardItDoesNotKnow(String reference) {
        assertThat(provider.charge(reference, Money.of("12", "USD"), "key-1"))
                .isEqualTo(new ChargeOutcome.Declined("card_unknown", false));
    }

    private ChargeOutcome charge(String token, String key) {
        return provider.charge(provider.attach(token).reference(), Money.of("12", "USD"), key);
    }

    @Test
    void givesEveryAttachItsOwnReference() {
        assertThat(provider.attach("tok_visa").reference()).isNotEqualTo(provider.attach("tok_visa").reference());
    }

    @ParameterizedTest
    @CsvSource({
            "tok_cardDeclined, payment_method.declined",
            "tok_nope,         payment_method.token_unknown",
            "TOK_VISA,         payment_method.token_unknown",
            "4242424242424242, payment_method.token_unknown"})
    void refusesOtherTokensWithoutQuotingThem(String token, String code) {
        assertThatThrownBy(() -> provider.attach(token))
                .isInstanceOfSatisfying(DomainValidationException.class,
                        e -> assertThat(e.code()).isEqualTo(code))
                .hasMessageNotContaining(token);
    }
}

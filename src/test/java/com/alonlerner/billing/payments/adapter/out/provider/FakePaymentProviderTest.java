package com.alonlerner.billing.payments.adapter.out.provider;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.alonlerner.billing.payments.domain.CardBrand;
import com.alonlerner.billing.payments.port.AttachedCard;
import com.alonlerner.billing.shared.DomainValidationException;
import com.alonlerner.billing.shared.FakeIdGenerator;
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
            "tok_chargeDeclined, VISA,       0341, chargeDeclined"})
    void attachesTheTestCards(String token, CardBrand brand, String last4, String behavior) {
        AttachedCard card = provider.attach(token);

        assertThat(card.brand()).isEqualTo(brand);
        assertThat(card.last4()).isEqualTo(last4);
        assertThat(card.expiry()).isEqualTo(YearMonth.of(2029, 12));
        assertThat(card.reference()).startsWith("pm_fake_" + behavior + "_");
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

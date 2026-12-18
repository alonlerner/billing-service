package com.alonlerner.billing.payments.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.alonlerner.billing.payments.PaymentMethodId;
import com.alonlerner.billing.shared.CustomerId;
import com.alonlerner.billing.shared.DomainValidationException;
import com.alonlerner.billing.shared.FakeIdGenerator;
import java.time.Clock;
import java.time.Instant;
import java.time.YearMonth;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.UUID;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

class PaymentMethodTest {

    private static final Instant NOW = Instant.parse("2026-12-18T10:15:30Z");
    private static final CustomerId CUSTOMER = new CustomerId(UUID.fromString("00000000-0000-7000-8000-0000000000aa"));
    private static final String TOKEN = "tok_visa_4242";
    private static final YearMonth EXPIRY = YearMonth.of(2028, 12);

    private final FakeIdGenerator ids = new FakeIdGenerator();
    private final Clock clock = Clock.fixed(NOW, ZoneOffset.UTC);

    @Test
    void createsAPaymentMethod() {
        PaymentMethod card = create(TOKEN, CardBrand.VISA, "4242", EXPIRY);

        assertThat(card.id()).isEqualTo(new PaymentMethodId(new FakeIdGenerator().newId()));
        assertThat(card.customerId()).isEqualTo(CUSTOMER);
        assertThat(card.token()).isEqualTo(TOKEN);
        assertThat(card.brand()).isEqualTo(CardBrand.VISA);
        assertThat(card.last4()).isEqualTo("4242");
        assertThat(card.expiry()).isEqualTo(EXPIRY);
        assertThat(card.createdAt()).isEqualTo(NOW);
    }

    @Test
    void rejectsMissingCustomer() {
        assertRejected(() -> PaymentMethod.create(ids, clock, null, TOKEN, CardBrand.VISA, "4242", EXPIRY),
                "payment_method.customer_required");
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {"", "   "})
    void rejectsMissingToken(String token) {
        assertRejected(() -> create(token, CardBrand.VISA, "4242", EXPIRY), "payment_method.token_required");
    }

    @ParameterizedTest
    @ValueSource(strings = {" tok_visa", "tok visa", "tok_visa\n", "tok\0visa", "tok_vísa", "tok_😀"})
    void rejectsTokenThatIsNotPrintableAsciiWithoutSpaces(String token) {
        assertRejected(() -> create(token, CardBrand.VISA, "4242", EXPIRY), "payment_method.token_invalid");
    }

    @Test
    void acceptsEveryPrintableAsciiCharacterInToken() {
        String token = "!\"#$%&'()*+,-./0123456789:;<=>?@AZ[\\]^_`az{|}~";

        assertThat(create(token, CardBrand.VISA, "4242", EXPIRY).token()).isEqualTo(token);
    }

    @Test
    void limitsTokenTo255Characters() {
        String longest = "t".repeat(255);

        assertThat(create(longest, CardBrand.VISA, "4242", EXPIRY).token()).isEqualTo(longest);
        assertRejected(() -> create(longest + "t", CardBrand.VISA, "4242", EXPIRY), "payment_method.token_too_long");
    }

    @Test
    void rejectsMissingBrand() {
        assertRejected(() -> create(TOKEN, null, "4242", EXPIRY), "payment_method.brand_required");
    }

    @Test
    void rejectsMissingLast4() {
        assertRejected(() -> create(TOKEN, CardBrand.VISA, null, EXPIRY), "payment_method.last4_required");
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "424", "42424", "424a", " 4242", "4242 ", "٤٢٤٢", "４２４２"})
    void rejectsLast4ThatIsNotExactlyFourAsciiDigits(String last4) {
        assertRejected(() -> create(TOKEN, CardBrand.VISA, last4, EXPIRY), "payment_method.last4_invalid");
    }

    @Test
    void keepsLeadingZerosInLast4() {
        assertThat(create(TOKEN, CardBrand.AMEX, "0005", EXPIRY).last4()).isEqualTo("0005");
    }

    @Test
    void rejectsMissingExpiry() {
        assertRejected(() -> create(TOKEN, CardBrand.VISA, "4242", null), "payment_method.expiry_required");
    }

    @Test
    void acceptsCardThatExpiresThisMonth() {
        assertThat(create(TOKEN, CardBrand.VISA, "4242", YearMonth.of(2026, 12)).expiry())
                .isEqualTo(YearMonth.of(2026, 12));
    }

    @Test
    void rejectsCardThatExpiredLastMonth() {
        assertRejected(() -> create(TOKEN, CardBrand.VISA, "4242", YearMonth.of(2026, 11)), "payment_method.expired");
    }

    @Test
    void acceptsCardUntilTheLastMicrosecondOfItsExpiryMonthInUtc() {
        Clock lastMoment = Clock.fixed(Instant.parse("2026-12-31T23:59:59.999999Z"), ZoneOffset.UTC);

        PaymentMethod card = PaymentMethod.create(ids, lastMoment, CUSTOMER, TOKEN, CardBrand.VISA, "4242",
                YearMonth.of(2026, 12));

        assertThat(card.expiry()).isEqualTo(YearMonth.of(2026, 12));
    }

    @Test
    void rejectsCardOnceItsExpiryMonthEndsInUtc() {
        Clock nextMonth = Clock.fixed(Instant.parse("2027-01-01T00:00:00Z"), ZoneOffset.UTC);

        assertRejected(() -> PaymentMethod.create(ids, nextMonth, CUSTOMER, TOKEN, CardBrand.VISA, "4242",
                YearMonth.of(2026, 12)), "payment_method.expired");
    }

    @Test
    void decidesExpiryInUtcWhateverTheClockZone() {
        // 23:30 UTC on Dec 31 is already Jan 1 in Jerusalem; the card is still valid in UTC.
        Clock jerusalem = Clock.fixed(Instant.parse("2026-12-31T23:30:00Z"), ZoneId.of("Asia/Jerusalem"));

        PaymentMethod card = PaymentMethod.create(ids, jerusalem, CUSTOMER, TOKEN, CardBrand.VISA, "4242",
                YearMonth.of(2026, 12));

        assertThat(card.expiry()).isEqualTo(YearMonth.of(2026, 12));
    }

    @Test
    void acceptsExpiryExactly20YearsAhead() {
        assertThat(create(TOKEN, CardBrand.VISA, "4242", YearMonth.of(2046, 12)).expiry())
                .isEqualTo(YearMonth.of(2046, 12));
    }

    @ParameterizedTest
    @ValueSource(strings = {"2047-01", "+99999-12", "+999999999-12"})
    void rejectsExpiryMoreThan20YearsAhead(String expiry) {
        YearMonth tooFar = YearMonth.parse(expiry);

        assertRejected(() -> create(TOKEN, CardBrand.VISA, "4242", tooFar), "payment_method.expiry_too_far");
    }

    @Test
    void rejectsMissingId() {
        assertRejected(() -> new PaymentMethodId(null), "payment_method.id_required");
    }

    @Test
    void restoresAStoredPaymentMethodAsGivenEvenIfExpiredSince() {
        PaymentMethodId id = new PaymentMethodId(ids.newId());
        YearMonth expired = YearMonth.of(2025, 1);

        PaymentMethod card = PaymentMethod.restore(id, CUSTOMER, TOKEN, CardBrand.MASTERCARD, "4444", expired, NOW);

        assertThat(card.id()).isEqualTo(id);
        assertThat(card.customerId()).isEqualTo(CUSTOMER);
        assertThat(card.token()).isEqualTo(TOKEN);
        assertThat(card.brand()).isEqualTo(CardBrand.MASTERCARD);
        assertThat(card.last4()).isEqualTo("4444");
        assertThat(card.expiry()).isEqualTo(expired);
        assertThat(card.createdAt()).isEqualTo(NOW);
    }

    @Test
    void isIdentifiedByItsId() {
        PaymentMethod first = create(TOKEN, CardBrand.VISA, "4242", EXPIRY);
        PaymentMethod second = create(TOKEN, CardBrand.VISA, "4242", EXPIRY);

        assertThat(first).isEqualTo(first).isNotEqualTo(second);
        assertThat(first.hashCode()).isEqualTo(first.id().hashCode());
    }

    private PaymentMethod create(String token, CardBrand brand, String last4, YearMonth expiry) {
        return PaymentMethod.create(ids, clock, CUSTOMER, token, brand, last4, expiry);
    }

    private static void assertRejected(ThrowingCallable call, String code) {
        assertThatThrownBy(call)
                .isInstanceOfSatisfying(DomainValidationException.class,
                        e -> assertThat(e.code()).isEqualTo(code));
    }
}

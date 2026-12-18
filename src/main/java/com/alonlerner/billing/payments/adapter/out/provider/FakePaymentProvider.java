package com.alonlerner.billing.payments.adapter.out.provider;

import com.alonlerner.billing.payments.domain.CardBrand;
import com.alonlerner.billing.payments.port.AttachedCard;
import com.alonlerner.billing.payments.port.PaymentProvider;
import com.alonlerner.billing.shared.DomainValidationException;
import com.alonlerner.billing.shared.IdGenerator;
import java.time.Clock;
import java.time.YearMonth;
import java.time.ZoneOffset;
import org.springframework.stereotype.Component;

/**
 * Stands in for a real payment provider, with a fixed set of test tokens. It keeps no state: the reference names
 * the token it came from, so charging can later tell how the card should behave.
 */
@Component
class FakePaymentProvider implements PaymentProvider {

    private static final int YEARS_UNTIL_EXPIRY = 3;

    private final IdGenerator ids;
    private final Clock clock;

    FakePaymentProvider(IdGenerator ids, Clock clock) {
        this.ids = ids;
        this.clock = clock;
    }

    @Override
    public AttachedCard attach(String token) {
        return switch (token) {
            case "tok_visa" -> card("visa", CardBrand.VISA, "4242");
            case "tok_mastercard" -> card("mastercard", CardBrand.MASTERCARD, "4444");
            case "tok_amex" -> card("amex", CardBrand.AMEX, "0005");
            // Attaches, but every charge on it is to be declined.
            case "tok_chargeDeclined" -> card("chargeDeclined", CardBrand.VISA, "0341");
            case "tok_cardDeclined" ->
                    throw new DomainValidationException("payment_method.declined", "The card was declined");
            // The token is not quoted: a client may have sent a real card number by mistake.
            default -> throw new DomainValidationException("payment_method.token_unknown", "Unknown card token");
        };
    }

    private AttachedCard card(String behavior, CardBrand brand, String last4) {
        YearMonth expiry = YearMonth.from(clock.instant().atOffset(ZoneOffset.UTC)).plusYears(YEARS_UNTIL_EXPIRY);
        return new AttachedCard("pm_fake_" + behavior + "_" + ids.newId(), brand, last4, expiry);
    }
}

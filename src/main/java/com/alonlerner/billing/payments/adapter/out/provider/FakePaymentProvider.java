package com.alonlerner.billing.payments.adapter.out.provider;

import com.alonlerner.billing.payments.domain.CardBrand;
import com.alonlerner.billing.payments.port.AttachedCard;
import com.alonlerner.billing.payments.port.ChargeOutcome;
import com.alonlerner.billing.payments.port.PaymentProvider;
import com.alonlerner.billing.payments.port.ProviderTimeoutException;
import com.alonlerner.billing.shared.DomainValidationException;
import com.alonlerner.billing.shared.IdGenerator;
import com.alonlerner.billing.shared.Money;
import java.time.Clock;
import java.time.YearMonth;
import java.time.ZoneOffset;
import org.springframework.stereotype.Component;

/**
 * Stands in for a real payment provider, with a fixed set of test tokens. It keeps no state: the card reference
 * names the token it came from, which decides how a charge behaves. A charge reference is made from the idempotency
 * key, so a repeated key gets the same answer.
 */
@Component
class FakePaymentProvider implements PaymentProvider {

    private static final int YEARS_UNTIL_EXPIRY = 3;
    private static final String CARD_PREFIX = "pm_fake_";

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
            // These attach, but their charges fail.
            case "tok_chargeDeclined" -> card("chargeDeclined", CardBrand.VISA, "0341");
            case "tok_insufficientFunds" -> card("insufficientFunds", CardBrand.VISA, "9995");
            case "tok_chargeTimeout" -> card("chargeTimeout", CardBrand.VISA, "0119");
            case "tok_cardDeclined" ->
                    throw new DomainValidationException("payment_method.declined", "The card was declined");
            // The token is not quoted: a client may have sent a real card number by mistake.
            default -> throw new DomainValidationException("payment_method.token_unknown", "Unknown card token");
        };
    }

    @Override
    public ChargeOutcome charge(String cardReference, Money amount, String idempotencyKey) {
        return switch (behaviorOf(cardReference)) {
            case "visa", "mastercard", "amex" -> new ChargeOutcome.Succeeded("ch_fake_" + idempotencyKey);
            case "chargeDeclined" -> new ChargeOutcome.Declined("card_declined", false);
            case "insufficientFunds" -> new ChargeOutcome.Declined("insufficient_funds", true);
            case "chargeTimeout" -> throw new ProviderTimeoutException("The provider did not answer");
            default -> new ChargeOutcome.Declined("card_unknown", false);
        };
    }

    /** The test behavior named in {@code pm_fake_<behavior>_<id>}, or an empty string for any other reference. */
    private static String behaviorOf(String cardReference) {
        if (!cardReference.startsWith(CARD_PREFIX)) {
            return "";
        }
        String rest = cardReference.substring(CARD_PREFIX.length());
        int end = rest.indexOf('_');
        return end < 0 ? "" : rest.substring(0, end);
    }

    private AttachedCard card(String behavior, CardBrand brand, String last4) {
        YearMonth expiry = YearMonth.from(clock.instant().atOffset(ZoneOffset.UTC)).plusYears(YEARS_UNTIL_EXPIRY);
        return new AttachedCard(CARD_PREFIX + behavior + "_" + ids.newId(), brand, last4, expiry);
    }
}

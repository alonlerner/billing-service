package com.alonlerner.billing.payments.port;

import com.alonlerner.billing.payments.domain.CardBrand;
import java.time.YearMonth;

/** A card as the provider reports it after attaching it. */
public record AttachedCard(String reference, CardBrand brand, String last4, YearMonth expiry) {
}

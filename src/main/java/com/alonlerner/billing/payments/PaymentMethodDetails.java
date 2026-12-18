package com.alonlerner.billing.payments;

import java.time.YearMonth;

/** What other modules may know about a saved card. The provider's reference stays inside payments. */
public record PaymentMethodDetails(PaymentMethodId id, String brand, String last4, YearMonth expiry) {
}

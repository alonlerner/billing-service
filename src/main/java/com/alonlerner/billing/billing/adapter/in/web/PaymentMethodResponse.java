package com.alonlerner.billing.billing.adapter.in.web;

import com.alonlerner.billing.payments.PaymentMethodDetails;
import java.util.UUID;

record PaymentMethodResponse(UUID id, String brand, String last4, int expiryMonth, int expiryYear) {

    static PaymentMethodResponse from(PaymentMethodDetails details) {
        return new PaymentMethodResponse(details.id().value(), details.brand(), details.last4(),
                details.expiry().getMonthValue(), details.expiry().getYear());
    }
}

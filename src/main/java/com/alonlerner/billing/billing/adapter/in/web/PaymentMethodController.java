package com.alonlerner.billing.billing.adapter.in.web;

import com.alonlerner.billing.billing.application.AddPaymentMethod;
import com.alonlerner.billing.shared.CustomerId;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** A customer's cards. Served by billing, which knows the customers; payments never calls billing. */
@RestController
@RequestMapping("/v1/customers/{customerId}/payment-methods")
class PaymentMethodController {

    private final AddPaymentMethod addPaymentMethod;

    PaymentMethodController(AddPaymentMethod addPaymentMethod) {
        this.addPaymentMethod = addPaymentMethod;
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    PaymentMethodResponse add(@PathVariable UUID customerId, @RequestBody AddPaymentMethodRequest request) {
        return PaymentMethodResponse.from(addPaymentMethod.add(new CustomerId(customerId), request.token()));
    }
}

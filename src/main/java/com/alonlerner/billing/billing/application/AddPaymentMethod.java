package com.alonlerner.billing.billing.application;

import com.alonlerner.billing.payments.PaymentMethodDetails;
import com.alonlerner.billing.payments.PaymentsApi;
import com.alonlerner.billing.shared.CustomerId;
import org.springframework.stereotype.Service;

/**
 * Billing checks the customer exists, then payments adds the card. Not {@code @Transactional}: payments calls the
 * provider, and customers are never deleted, so the check cannot go stale.
 */
@Service
public class AddPaymentMethod {

    private final CustomerQueries customers;
    private final PaymentsApi payments;

    public AddPaymentMethod(CustomerQueries customers, PaymentsApi payments) {
        this.customers = customers;
        this.payments = payments;
    }

    public PaymentMethodDetails add(CustomerId customerId, String token) {
        customers.get(customerId);
        return payments.addPaymentMethod(customerId, token);
    }
}

package com.alonlerner.billing.payments.application;

import com.alonlerner.billing.payments.PaymentMethodId;
import com.alonlerner.billing.payments.domain.PaymentMethod;
import com.alonlerner.billing.payments.port.PaymentMethodRepository;
import com.alonlerner.billing.shared.DuplicateException;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

/** Enforces the same token uniqueness as the database. */
class InMemoryPaymentMethodRepository implements PaymentMethodRepository {

    private final Map<PaymentMethodId, PaymentMethod> paymentMethods = new HashMap<>();

    @Override
    public void add(PaymentMethod paymentMethod) {
        if (paymentMethods.values().stream().anyMatch(other -> other.token().equals(paymentMethod.token()))) {
            throw new DuplicateException("payment_method.duplicate", "This card is already attached to a customer");
        }
        paymentMethods.put(paymentMethod.id(), paymentMethod);
    }

    @Override
    public Optional<PaymentMethod> findById(PaymentMethodId id) {
        return Optional.ofNullable(paymentMethods.get(id));
    }
}

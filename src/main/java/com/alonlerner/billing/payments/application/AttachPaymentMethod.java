package com.alonlerner.billing.payments.application;

import com.alonlerner.billing.payments.PaymentMethodDetails;
import com.alonlerner.billing.payments.PaymentsApi;
import com.alonlerner.billing.payments.domain.PaymentMethod;
import com.alonlerner.billing.payments.port.AttachedCard;
import com.alonlerner.billing.payments.port.PaymentMethodRepository;
import com.alonlerner.billing.payments.port.PaymentProvider;
import com.alonlerner.billing.shared.CustomerId;
import com.alonlerner.billing.shared.DomainValidationException;
import com.alonlerner.billing.shared.IdGenerator;
import java.time.Clock;
import org.springframework.stereotype.Service;

/**
 * Deliberately not {@code @Transactional}: no database connection is held while the provider is called. The
 * repository saves in its own transaction. If that save fails, the provider keeps an unused reference.
 */
@Service
class AttachPaymentMethod implements PaymentsApi {

    private final PaymentProvider provider;
    private final PaymentMethodRepository paymentMethods;
    private final IdGenerator ids;
    private final Clock clock;

    AttachPaymentMethod(PaymentProvider provider, PaymentMethodRepository paymentMethods, IdGenerator ids,
            Clock clock) {
        this.provider = provider;
        this.paymentMethods = paymentMethods;
        this.ids = ids;
        this.clock = clock;
    }

    @Override
    public PaymentMethodDetails addPaymentMethod(CustomerId customerId, String token) {
        if (token == null || token.isBlank()) {
            throw new DomainValidationException("payment_method.token_required", "Card token is required");
        }
        AttachedCard card = provider.attach(token);
        PaymentMethod paymentMethod = PaymentMethod.create(ids, clock, customerId, card.reference(), card.brand(),
                card.last4(), card.expiry());
        paymentMethods.add(paymentMethod);
        return new PaymentMethodDetails(paymentMethod.id(), paymentMethod.brand().name(), paymentMethod.last4(),
                paymentMethod.expiry());
    }
}

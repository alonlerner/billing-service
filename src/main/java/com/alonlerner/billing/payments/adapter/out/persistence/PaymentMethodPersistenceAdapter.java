package com.alonlerner.billing.payments.adapter.out.persistence;

import com.alonlerner.billing.payments.PaymentMethodId;
import com.alonlerner.billing.payments.domain.PaymentMethod;
import com.alonlerner.billing.payments.port.PaymentMethodRepository;
import com.alonlerner.billing.platform.persistence.ConstraintViolations;
import com.alonlerner.billing.shared.DuplicateException;
import java.util.Optional;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Component;

@Component
class PaymentMethodPersistenceAdapter implements PaymentMethodRepository {

    private static final String UNIQUE_TOKEN = "uq_payment_methods_token";

    private final PaymentMethodJpaRepository paymentMethods;

    PaymentMethodPersistenceAdapter(PaymentMethodJpaRepository paymentMethods) {
        this.paymentMethods = paymentMethods;
    }

    /**
     * A missing customer is not translated: billing checks the customer first, so a foreign key violation here is
     * a bug and surfaces as one.
     */
    @Override
    public void add(PaymentMethod paymentMethod) {
        try {
            // Flush now, so a duplicate token fails here and can be translated, not later at commit.
            paymentMethods.saveAndFlush(PaymentMethodJpaEntity.fromDomain(paymentMethod));
        } catch (DataIntegrityViolationException e) {
            if (ConstraintViolations.violates(e, UNIQUE_TOKEN)) {
                // The token is not quoted: it identifies a card at the provider.
                throw new DuplicateException("payment_method.duplicate",
                        "This card is already attached to a customer");
            }
            throw e;
        }
    }

    @Override
    public Optional<PaymentMethod> findById(PaymentMethodId id) {
        return paymentMethods.findById(id.value()).map(PaymentMethodJpaEntity::toDomain);
    }
}

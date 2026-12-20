package com.alonlerner.billing.payments.application;

import com.alonlerner.billing.payments.ChargeResult;
import com.alonlerner.billing.payments.PaymentAttemptDetails;
import com.alonlerner.billing.payments.PaymentMethodDetails;
import com.alonlerner.billing.payments.PaymentMethodId;
import com.alonlerner.billing.payments.PaymentsApi;
import com.alonlerner.billing.payments.domain.PaymentAttempt;
import com.alonlerner.billing.payments.domain.PaymentMethod;
import com.alonlerner.billing.payments.port.PaymentAttemptRepository;
import com.alonlerner.billing.payments.port.PaymentMethodRepository;
import com.alonlerner.billing.shared.CustomerId;
import com.alonlerner.billing.shared.InvoiceId;
import com.alonlerner.billing.shared.Money;
import java.util.List;
import java.util.Optional;
import org.springframework.stereotype.Service;

/** The payments API: hands each call to its use case. */
@Service
class PaymentsService implements PaymentsApi {

    private final AttachPaymentMethod attachPaymentMethod;
    private final ChargeCard chargeCard;
    private final PaymentMethodRepository paymentMethods;

    private final PaymentAttemptRepository attempts;

    PaymentsService(AttachPaymentMethod attachPaymentMethod, ChargeCard chargeCard,
            PaymentMethodRepository paymentMethods, PaymentAttemptRepository attempts) {
        this.attempts = attempts;
        this.attachPaymentMethod = attachPaymentMethod;
        this.chargeCard = chargeCard;
        this.paymentMethods = paymentMethods;
    }

    @Override
    public PaymentMethodDetails addPaymentMethod(CustomerId customerId, String token) {
        return attachPaymentMethod.addPaymentMethod(customerId, token);
    }

    @Override
    public Optional<PaymentMethodDetails> findPaymentMethod(CustomerId customerId, PaymentMethodId paymentMethodId) {
        return paymentMethods.findById(paymentMethodId)
                .filter(found -> found.customerId().equals(customerId))
                .map(PaymentsService::details);
    }

    @Override
    public ChargeResult charge(InvoiceId invoiceId, CustomerId customerId, PaymentMethodId paymentMethodId,
            Money amount) {
        return chargeCard.charge(invoiceId, customerId, paymentMethodId, amount);
    }

    @Override
    public List<PaymentAttemptDetails> attemptsFor(InvoiceId invoiceId) {
        return attempts.findByInvoiceId(invoiceId).stream().map(PaymentsService::details).toList();
    }

    private static PaymentAttemptDetails details(PaymentAttempt attempt) {
        PaymentAttemptDetails.Status status = switch (attempt.status()) {
            case PENDING -> PaymentAttemptDetails.Status.PENDING;
            case SUCCEEDED -> PaymentAttemptDetails.Status.SUCCEEDED;
            case FAILED -> PaymentAttemptDetails.Status.FAILED;
            case UNKNOWN -> PaymentAttemptDetails.Status.UNKNOWN;
        };
        return new PaymentAttemptDetails(attempt.id(), attempt.attemptNumber(), status, attempt.amount(),
                attempt.declineCode(), attempt.retryable(), attempt.paymentMethodId(), attempt.createdAt(),
                attempt.completedAt());
    }

    static PaymentMethodDetails details(PaymentMethod paymentMethod) {
        return new PaymentMethodDetails(paymentMethod.id(), paymentMethod.brand().name(), paymentMethod.last4(),
                paymentMethod.expiry());
    }
}

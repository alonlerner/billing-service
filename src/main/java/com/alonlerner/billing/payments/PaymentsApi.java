package com.alonlerner.billing.payments;

import com.alonlerner.billing.shared.CustomerId;
import com.alonlerner.billing.shared.DomainValidationException;
import com.alonlerner.billing.shared.DuplicateException;
import com.alonlerner.billing.shared.InvoiceId;
import com.alonlerner.billing.shared.Money;
import com.alonlerner.billing.shared.NotFoundException;
import java.util.List;
import java.util.Optional;

/** The only way other modules call payments. */
public interface PaymentsApi {

    /**
     * Attaches the card behind a one-time token to the customer and saves it. The caller has already confirmed
     * that the customer exists. Calls the payment provider, so don't call it inside a transaction.
     *
     * @throws DomainValidationException with code {@code payment_method.token_required},
     *         {@code payment_method.token_unknown} or {@code payment_method.declined}
     * @throws DuplicateException with code {@code payment_method.duplicate}
     */
    PaymentMethodDetails addPaymentMethod(CustomerId customerId, String token);

    /** The card, if it exists and belongs to the customer. */
    Optional<PaymentMethodDetails> findPaymentMethod(CustomerId customerId, PaymentMethodId paymentMethodId);

    /**
     * Charges the customer's card for an invoice, recording the attempt before calling the provider. Must not be
     * called inside a transaction: the record has to be committed even if the caller fails afterwards.
     *
     * @throws NotFoundException with code {@code payment_method.not_found} if the customer has no such card
     * @throws DomainValidationException with code {@code payment.amount_not_positive}
     * @throws DuplicateException with code {@code payment.invoice_already_paid} or
     *         {@code payment.attempt_in_progress}
     */
    ChargeResult charge(InvoiceId invoiceId, CustomerId customerId, PaymentMethodId paymentMethodId, Money amount);

    /**
     * Every attempt to charge for the invoice, in attempt order. Empty if there are none, or no such invoice: the
     * caller checks that the invoice exists.
     */
    List<PaymentAttemptDetails> attemptsFor(InvoiceId invoiceId);
}

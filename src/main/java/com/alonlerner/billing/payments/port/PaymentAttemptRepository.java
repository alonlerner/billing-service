package com.alonlerner.billing.payments.port;

import com.alonlerner.billing.payments.PaymentAttemptId;
import com.alonlerner.billing.payments.domain.PaymentAttempt;
import com.alonlerner.billing.shared.DuplicateException;
import com.alonlerner.billing.shared.InvalidStateTransitionException;
import com.alonlerner.billing.shared.InvoiceId;
import java.util.List;
import java.util.Optional;

/** Each write commits on its own: an attempt must be stored before the provider is called. */
public interface PaymentAttemptRepository {

    /**
     * Saves a new attempt. Call it outside a transaction: after a refused insert it reads the invoice's attempts to
     * say why, which a failed Postgres transaction cannot do.
     *
     * @throws DuplicateException with code {@code payment.invoice_already_paid} if an attempt for the invoice has
     *         succeeded, or {@code payment.attempt_in_progress} if one is still unresolved
     */
    void add(PaymentAttempt attempt);

    /**
     * Saves the outcome of an attempt that is still PENDING in the database.
     *
     * @throws InvalidStateTransitionException with code {@code payment.attempt_not_pending} if the stored attempt
     *         already has an outcome
     */
    void update(PaymentAttempt attempt);

    Optional<PaymentAttempt> findById(PaymentAttemptId id);

    /** The invoice's attempts, ordered by attempt number. */
    List<PaymentAttempt> findByInvoiceId(InvoiceId invoiceId);

    /** The highest attempt number used for the invoice, or 0 if it has no attempts. */
    int highestAttemptNumber(InvoiceId invoiceId);
}

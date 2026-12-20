package com.alonlerner.billing.payments.adapter.out.persistence;

import com.alonlerner.billing.payments.PaymentAttemptId;
import com.alonlerner.billing.payments.domain.PaymentAttempt;
import com.alonlerner.billing.payments.domain.PaymentAttemptStatus;
import com.alonlerner.billing.payments.port.PaymentAttemptRepository;
import com.alonlerner.billing.platform.persistence.ConstraintViolations;
import com.alonlerner.billing.shared.DuplicateException;
import com.alonlerner.billing.shared.InvalidStateTransitionException;
import com.alonlerner.billing.shared.InvoiceId;
import java.util.List;
import java.util.Optional;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Component
class PaymentAttemptPersistenceAdapter implements PaymentAttemptRepository {

    private static final String ONE_NOT_FAILED_PER_INVOICE = "uq_payment_attempts_not_failed";
    /** Two callers that read the same highest number collide here first. */
    private static final String UNIQUE_NUMBER_PER_INVOICE = "uq_payment_attempts_invoice_number";

    private final PaymentAttemptJpaRepository attempts;

    PaymentAttemptPersistenceAdapter(PaymentAttemptJpaRepository attempts) {
        this.attempts = attempts;
    }

    @Override
    public void add(PaymentAttempt attempt) {
        try {
            attempts.saveAndFlush(PaymentAttemptJpaEntity.fromDomain(attempt));
        } catch (DataIntegrityViolationException e) {
            if (ConstraintViolations.violates(e, ONE_NOT_FAILED_PER_INVOICE)
                    || ConstraintViolations.violates(e, UNIQUE_NUMBER_PER_INVOICE)) {
                throw refused(attempt.invoiceId());
            }
            throw e;
        }
    }

    /** One transaction, so that the version check covers the status read here. */
    @Override
    @Transactional
    public void update(PaymentAttempt attempt) {
        PaymentAttemptJpaEntity entity = attempts.findById(attempt.id().value()).orElseThrow(
                () -> new IllegalStateException(
                        "Cannot update an attempt that was never added: " + attempt.id().value()));
        if (!entity.isPending()) {
            throw new InvalidStateTransitionException("payment.attempt_not_pending",
                    "Payment attempt already has an outcome");
        }
        entity.apply(attempt);
        attempts.saveAndFlush(entity);
    }

    @Override
    public Optional<PaymentAttempt> findById(PaymentAttemptId id) {
        return attempts.findById(id.value()).map(PaymentAttemptJpaEntity::toDomain);
    }

    @Override
    public List<PaymentAttempt> findByInvoiceId(InvoiceId invoiceId) {
        return attempts.findByInvoiceIdOrderByAttemptNumber(invoiceId.value()).stream()
                .map(PaymentAttemptJpaEntity::toDomain)
                .toList();
    }

    @Override
    public int highestAttemptNumber(InvoiceId invoiceId) {
        return attempts.highestAttemptNumber(invoiceId.value());
    }

    /** Only chooses the error to report: the insert has already been refused. */
    private DuplicateException refused(InvoiceId invoiceId) {
        if (attempts.existsByInvoiceIdAndStatus(invoiceId.value(), PaymentAttemptStatus.SUCCEEDED)) {
            return new DuplicateException("payment.invoice_already_paid", "The invoice is already paid");
        }
        return new DuplicateException("payment.attempt_in_progress",
                "A payment for this invoice is already in progress");
    }
}

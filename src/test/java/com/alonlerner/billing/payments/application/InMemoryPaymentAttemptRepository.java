package com.alonlerner.billing.payments.application;

import com.alonlerner.billing.payments.PaymentAttemptId;
import com.alonlerner.billing.payments.domain.PaymentAttempt;
import com.alonlerner.billing.payments.domain.PaymentAttemptStatus;
import com.alonlerner.billing.payments.port.PaymentAttemptRepository;
import com.alonlerner.billing.shared.DuplicateException;
import com.alonlerner.billing.shared.InvalidStateTransitionException;
import com.alonlerner.billing.shared.InvoiceId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** Refuses what the database refuses, and keeps copies, so only saved changes are visible. */
class InMemoryPaymentAttemptRepository implements PaymentAttemptRepository {

    private final Map<PaymentAttemptId, PaymentAttempt> attempts = new LinkedHashMap<>();
    boolean failUpdates;

    @Override
    public void add(PaymentAttempt attempt) {
        List<PaymentAttempt> existing = of(attempt.invoiceId());
        if (existing.stream().anyMatch(other -> other.status() == PaymentAttemptStatus.SUCCEEDED)) {
            throw new DuplicateException("payment.invoice_already_paid", "The invoice is already paid");
        }
        if (existing.stream().anyMatch(other -> other.status() != PaymentAttemptStatus.FAILED)) {
            throw new DuplicateException("payment.attempt_in_progress",
                    "A payment for this invoice is already in progress");
        }
        attempts.put(attempt.id(), copy(attempt));
    }

    @Override
    public void update(PaymentAttempt attempt) {
        if (failUpdates) {
            throw new IllegalStateException("The database is down");
        }
        if (attempts.get(attempt.id()).status() != PaymentAttemptStatus.PENDING) {
            throw new InvalidStateTransitionException("payment.attempt_not_pending",
                    "Payment attempt already has an outcome");
        }
        attempts.put(attempt.id(), copy(attempt));
    }

    @Override
    public Optional<PaymentAttempt> findById(PaymentAttemptId id) {
        return Optional.ofNullable(attempts.get(id)).map(InMemoryPaymentAttemptRepository::copy);
    }

    @Override
    public List<PaymentAttempt> findByInvoiceId(InvoiceId invoiceId) {
        return of(invoiceId).stream()
                .sorted(Comparator.comparingInt(PaymentAttempt::attemptNumber))
                .map(InMemoryPaymentAttemptRepository::copy)
                .toList();
    }

    @Override
    public int highestAttemptNumber(InvoiceId invoiceId) {
        return of(invoiceId).stream().mapToInt(PaymentAttempt::attemptNumber).max().orElse(0);
    }

    List<PaymentAttempt> of(InvoiceId invoiceId) {
        return new ArrayList<>(attempts.values().stream()
                .filter(attempt -> attempt.invoiceId().equals(invoiceId))
                .toList());
    }

    private static PaymentAttempt copy(PaymentAttempt attempt) {
        return PaymentAttempt.restore(attempt.id(), attempt.invoiceId(), attempt.paymentMethodId(), attempt.amount(),
                attempt.attemptNumber(), attempt.status(), attempt.providerReference(), attempt.declineCode(),
                attempt.retryable(), attempt.completedAt(), attempt.createdAt());
    }
}

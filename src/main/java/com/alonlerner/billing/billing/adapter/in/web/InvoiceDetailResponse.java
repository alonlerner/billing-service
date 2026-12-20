package com.alonlerner.billing.billing.adapter.in.web;

import com.alonlerner.billing.billing.application.InvoiceQueries.InvoiceDetail;
import com.alonlerner.billing.billing.domain.Invoice;
import com.alonlerner.billing.billing.domain.InvoiceStatus;
import com.alonlerner.billing.payments.PaymentAttemptDetails;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

record InvoiceDetailResponse(UUID id, String number, UUID subscriptionId, PeriodJson period, MoneyJson total,
        InvoiceStatus status, @Nullable Instant paidAt, Instant createdAt, List<Line> lines, List<Attempt> attempts) {

    record Line(String description, MoneyJson amount) {
    }

    record Attempt(UUID id, int attemptNumber, PaymentAttemptDetails.Status status, MoneyJson amount,
            @Nullable String declineCode, @Nullable Boolean retryable, UUID paymentMethodId, Instant createdAt,
            @Nullable Instant completedAt) {

        static Attempt from(PaymentAttemptDetails attempt) {
            return new Attempt(attempt.id().value(), attempt.attemptNumber(), attempt.status(),
                    MoneyJson.from(attempt.amount()), attempt.declineCode(), attempt.retryable(),
                    attempt.paymentMethodId().value(), attempt.createdAt(), attempt.completedAt());
        }
    }

    static InvoiceDetailResponse from(InvoiceDetail detail) {
        Invoice invoice = detail.invoice();
        return new InvoiceDetailResponse(invoice.id().value(), invoice.displayNumber(),
                invoice.subscriptionId().value(), PeriodJson.from(invoice.period()), MoneyJson.from(invoice.total()),
                invoice.status(), invoice.paidAt(), invoice.createdAt(),
                invoice.lines().stream()
                        .map(line -> new Line(line.description(), MoneyJson.from(line.amount())))
                        .toList(),
                detail.attempts().stream().map(Attempt::from).toList());
    }
}

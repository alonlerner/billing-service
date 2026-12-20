package com.alonlerner.billing.payments;

import com.alonlerner.billing.shared.Money;
import java.time.Instant;
import org.jspecify.annotations.Nullable;

/**
 * What other modules may know about one try to charge a card. The provider's reference stays inside payments.
 * {@code declineCode} and {@code retryable} are set only for a FAILED attempt, and {@code completedAt} is null while
 * the attempt is PENDING.
 */
public record PaymentAttemptDetails(PaymentAttemptId id, int attemptNumber, Status status, Money amount,
        @Nullable String declineCode, @Nullable Boolean retryable, PaymentMethodId paymentMethodId,
        Instant createdAt, @Nullable Instant completedAt) {

    public enum Status {
        PENDING,
        SUCCEEDED,
        FAILED,
        UNKNOWN
    }
}

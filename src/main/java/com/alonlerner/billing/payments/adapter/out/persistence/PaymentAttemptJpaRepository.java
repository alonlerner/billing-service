package com.alonlerner.billing.payments.adapter.out.persistence;

import com.alonlerner.billing.payments.domain.PaymentAttemptStatus;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

interface PaymentAttemptJpaRepository extends JpaRepository<PaymentAttemptJpaEntity, UUID> {

    List<PaymentAttemptJpaEntity> findByInvoiceIdOrderByAttemptNumber(UUID invoiceId);

    boolean existsByInvoiceIdAndStatus(UUID invoiceId, PaymentAttemptStatus status);

    @Query("select coalesce(max(a.attemptNumber), 0) from PaymentAttemptJpaEntity a where a.invoiceId = :invoiceId")
    int highestAttemptNumber(UUID invoiceId);
}

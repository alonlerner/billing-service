package com.alonlerner.billing.billing.adapter.out.persistence;

import java.util.List;
import java.util.UUID;
import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

interface InvoiceJpaRepository extends JpaRepository<InvoiceJpaEntity, UUID> {

    List<InvoiceJpaEntity> findByCustomerIdAndIdLessThanOrderByIdDesc(UUID customerId, UUID before, Limit limit);

    @Query(value = "SELECT nextval('invoice_number_seq')", nativeQuery = true)
    long nextNumber();
}

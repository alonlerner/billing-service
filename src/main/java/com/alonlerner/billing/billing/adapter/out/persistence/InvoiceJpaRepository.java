package com.alonlerner.billing.billing.adapter.out.persistence;

import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

interface InvoiceJpaRepository extends JpaRepository<InvoiceJpaEntity, UUID> {

    @Query(value = "SELECT nextval('invoice_number_seq')", nativeQuery = true)
    long nextNumber();
}

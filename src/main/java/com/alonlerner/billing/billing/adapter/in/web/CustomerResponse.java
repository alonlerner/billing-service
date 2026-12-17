package com.alonlerner.billing.billing.adapter.in.web;

import com.alonlerner.billing.billing.domain.Customer;
import java.time.Instant;
import java.util.UUID;

record CustomerResponse(UUID id, String name, String email, Instant createdAt) {

    static CustomerResponse from(Customer customer) {
        return new CustomerResponse(customer.id().value(), customer.name(), customer.email().value(),
                customer.createdAt());
    }
}

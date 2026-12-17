package com.alonlerner.billing.billing.application;

import com.alonlerner.billing.billing.domain.Customer;
import com.alonlerner.billing.billing.port.CustomerRepository;
import com.alonlerner.billing.shared.CustomerId;
import com.alonlerner.billing.shared.NotFoundException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional(readOnly = true)
public class CustomerQueries {

    private final CustomerRepository customers;

    public CustomerQueries(CustomerRepository customers) {
        this.customers = customers;
    }

    public Customer get(CustomerId id) {
        return customers.findById(id)
                .orElseThrow(() -> new NotFoundException("customer.not_found", "Customer not found: " + id.value()));
    }
}

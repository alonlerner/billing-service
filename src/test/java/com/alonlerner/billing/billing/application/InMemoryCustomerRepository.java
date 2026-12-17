package com.alonlerner.billing.billing.application;

import com.alonlerner.billing.billing.domain.Customer;
import com.alonlerner.billing.billing.port.CustomerRepository;
import com.alonlerner.billing.shared.CustomerId;
import com.alonlerner.billing.shared.DuplicateException;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

/** Enforces the same email uniqueness as the database. */
class InMemoryCustomerRepository implements CustomerRepository {

    private final Map<CustomerId, Customer> customers = new HashMap<>();

    @Override
    public void add(Customer customer) {
        if (customers.values().stream().anyMatch(other -> other.email().equals(customer.email()))) {
            throw new DuplicateException("customer.email_taken",
                    "Another customer already uses this email: " + customer.email());
        }
        customers.put(customer.id(), customer);
    }

    @Override
    public Optional<Customer> findById(CustomerId id) {
        return Optional.ofNullable(customers.get(id));
    }
}

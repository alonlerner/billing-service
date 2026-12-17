package com.alonlerner.billing.billing.adapter.out.persistence;

import com.alonlerner.billing.billing.domain.Customer;
import com.alonlerner.billing.billing.port.CustomerRepository;
import com.alonlerner.billing.platform.persistence.ConstraintViolations;
import com.alonlerner.billing.shared.CustomerId;
import com.alonlerner.billing.shared.DuplicateException;
import java.util.Optional;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Component;

@Component
class CustomerPersistenceAdapter implements CustomerRepository {

    private static final String UNIQUE_EMAIL = "uq_customers_email";

    private final CustomerJpaRepository customers;

    CustomerPersistenceAdapter(CustomerJpaRepository customers) {
        this.customers = customers;
    }

    @Override
    public void add(Customer customer) {
        try {
            // Flush now, so a duplicate email fails here and can be translated, not later at commit.
            customers.saveAndFlush(CustomerJpaEntity.fromDomain(customer));
        } catch (DataIntegrityViolationException e) {
            if (ConstraintViolations.violates(e, UNIQUE_EMAIL)) {
                throw new DuplicateException("customer.email_taken",
                        "Another customer already uses this email: " + customer.email());
            }
            throw e;
        }
    }

    @Override
    public Optional<Customer> findById(CustomerId id) {
        return customers.findById(id.value()).map(CustomerJpaEntity::toDomain);
    }
}

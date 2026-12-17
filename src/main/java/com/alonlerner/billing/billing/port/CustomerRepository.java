package com.alonlerner.billing.billing.port;

import com.alonlerner.billing.billing.domain.Customer;
import com.alonlerner.billing.shared.CustomerId;
import com.alonlerner.billing.shared.DuplicateException;
import java.util.Optional;

public interface CustomerRepository {

    /**
     * Saves a new customer.
     *
     * @throws DuplicateException with code {@code customer.email_taken} if another customer uses the same email
     */
    void add(Customer customer);

    Optional<Customer> findById(CustomerId id);
}

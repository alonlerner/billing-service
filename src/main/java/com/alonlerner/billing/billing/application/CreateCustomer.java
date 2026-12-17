package com.alonlerner.billing.billing.application;

import com.alonlerner.billing.billing.domain.Customer;
import com.alonlerner.billing.billing.port.CustomerRepository;
import com.alonlerner.billing.shared.Email;
import com.alonlerner.billing.shared.IdGenerator;
import java.time.Clock;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class CreateCustomer {

    private final CustomerRepository customers;
    private final IdGenerator ids;
    private final Clock clock;

    public CreateCustomer(CustomerRepository customers, IdGenerator ids, Clock clock) {
        this.customers = customers;
        this.ids = ids;
        this.clock = clock;
    }

    /** A taken email is not checked here: the repository reports it when the database rejects the insert. */
    @Transactional
    public Customer create(String name, String email) {
        Customer customer = Customer.create(ids, clock, name, Email.of(email));
        customers.add(customer);
        return customer;
    }
}

package com.alonlerner.billing.billing.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.alonlerner.billing.billing.domain.Customer;
import com.alonlerner.billing.shared.CustomerId;
import com.alonlerner.billing.shared.Email;
import com.alonlerner.billing.shared.FakeIdGenerator;
import com.alonlerner.billing.shared.NotFoundException;
import java.time.Clock;
import org.junit.jupiter.api.Test;

class CustomerQueriesTest {

    private final InMemoryCustomerRepository customers = new InMemoryCustomerRepository();
    private final CustomerQueries queries = new CustomerQueries(customers);
    private final FakeIdGenerator ids = new FakeIdGenerator();

    @Test
    void returnsAStoredCustomer() {
        Customer customer = Customer.create(ids, Clock.systemUTC(), "Dana", Email.of("dana@example.com"));
        customers.add(customer);

        assertThat(queries.get(customer.id())).isEqualTo(customer);
    }

    @Test
    void reportsAnUnknownCustomer() {
        CustomerId unknown = new CustomerId(ids.newId());

        assertThatThrownBy(() -> queries.get(unknown))
                .isInstanceOfSatisfying(NotFoundException.class,
                        e -> assertThat(e.code()).isEqualTo("customer.not_found"));
    }
}

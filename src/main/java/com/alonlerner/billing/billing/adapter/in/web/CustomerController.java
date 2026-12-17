package com.alonlerner.billing.billing.adapter.in.web;

import com.alonlerner.billing.billing.application.CreateCustomer;
import com.alonlerner.billing.billing.application.CustomerQueries;
import com.alonlerner.billing.billing.domain.Customer;
import com.alonlerner.billing.shared.CustomerId;
import java.net.URI;
import java.util.UUID;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/v1/customers")
class CustomerController {

    private final CreateCustomer createCustomer;
    private final CustomerQueries customerQueries;

    CustomerController(CreateCustomer createCustomer, CustomerQueries customerQueries) {
        this.createCustomer = createCustomer;
        this.customerQueries = customerQueries;
    }

    @PostMapping
    ResponseEntity<CustomerResponse> create(@RequestBody CreateCustomerRequest request) {
        Customer customer = createCustomer.create(request.name(), request.email());
        URI location = URI.create("/v1/customers/" + customer.id().value());
        return ResponseEntity.created(location).body(CustomerResponse.from(customer));
    }

    @GetMapping("/{id}")
    CustomerResponse get(@PathVariable UUID id) {
        return CustomerResponse.from(customerQueries.get(new CustomerId(id)));
    }
}

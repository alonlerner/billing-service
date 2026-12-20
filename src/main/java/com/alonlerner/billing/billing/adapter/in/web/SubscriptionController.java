package com.alonlerner.billing.billing.adapter.in.web;

import com.alonlerner.billing.billing.application.CancelSubscription;
import com.alonlerner.billing.billing.application.SubscribeCustomer;
import com.alonlerner.billing.billing.application.SubscriptionQueries;
import com.alonlerner.billing.billing.domain.CancelTiming;
import com.alonlerner.billing.billing.domain.PlanId;
import com.alonlerner.billing.billing.domain.Subscription;
import com.alonlerner.billing.billing.domain.SubscriptionId;
import com.alonlerner.billing.billing.domain.SubscriptionStatus;
import com.alonlerner.billing.payments.PaymentMethodId;
import com.alonlerner.billing.shared.CustomerId;
import java.net.URI;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/v1/subscriptions")
class SubscriptionController {

    private final SubscribeCustomer subscribeCustomer;
    private final SubscriptionQueries subscriptionQueries;
    private final CancelSubscription cancelSubscription;

    SubscriptionController(SubscribeCustomer subscribeCustomer, SubscriptionQueries subscriptionQueries,
            CancelSubscription cancelSubscription) {
        this.subscribeCustomer = subscribeCustomer;
        this.subscriptionQueries = subscriptionQueries;
        this.cancelSubscription = cancelSubscription;
    }

    /** Answers 201 once the first period is paid, or 202 while the outcome of the charge is unknown (D60). */
    @PostMapping
    ResponseEntity<SubscriptionResponse> create(@RequestBody CreateSubscriptionRequest request) {
        Subscription subscription = subscribeCustomer.subscribe(new CustomerId(request.customerId()),
                new PlanId(request.planId()), new PaymentMethodId(request.paymentMethodId()));
        HttpStatus status = subscription.status() == SubscriptionStatus.INCOMPLETE
                ? HttpStatus.ACCEPTED
                : HttpStatus.CREATED;
        return ResponseEntity.status(status)
                .location(URI.create("/v1/subscriptions/" + subscription.id().value()))
                .body(SubscriptionResponse.from(subscription));
    }

    @PostMapping("/{id}/cancel")
    SubscriptionResponse cancel(@PathVariable UUID id, @RequestBody CancelSubscriptionRequest request) {
        return SubscriptionResponse.from(
                cancelSubscription.cancel(new SubscriptionId(id), CancelTiming.of(request.when())));
    }

    @PostMapping("/{id}/undo-cancel")
    SubscriptionResponse undoCancel(@PathVariable UUID id) {
        return SubscriptionResponse.from(cancelSubscription.undoCancel(new SubscriptionId(id)));
    }

    @GetMapping("/{id}")
    SubscriptionResponse get(@PathVariable UUID id) {
        return SubscriptionResponse.from(subscriptionQueries.get(new SubscriptionId(id)));
    }
}

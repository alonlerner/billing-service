package com.alonlerner.billing.billing.application;

import com.alonlerner.billing.billing.domain.Invoice;
import com.alonlerner.billing.billing.domain.Plan;
import com.alonlerner.billing.billing.domain.PlanId;
import com.alonlerner.billing.billing.domain.Subscription;
import com.alonlerner.billing.billing.domain.SubscriptionId;
import com.alonlerner.billing.billing.port.InvoiceNumbers;
import com.alonlerner.billing.billing.port.InvoiceRepository;
import com.alonlerner.billing.billing.port.SubscriptionRepository;
import com.alonlerner.billing.payments.ChargeResult;
import com.alonlerner.billing.payments.PaymentMethodId;
import com.alonlerner.billing.payments.PaymentsApi;
import com.alonlerner.billing.shared.CustomerId;
import com.alonlerner.billing.shared.DomainValidationException;
import com.alonlerner.billing.shared.DuplicateException;
import com.alonlerner.billing.shared.IdGenerator;
import com.alonlerner.billing.shared.InvoiceId;
import com.alonlerner.billing.shared.NotFoundException;
import java.time.Clock;
import java.util.Map;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionOperations;

/**
 * Subscribes a customer and charges the first period (D44). Not {@code @Transactional}: the subscription and its
 * invoice are committed first, the card is charged with no transaction open, and a second transaction applies the
 * outcome. If anything fails after money may have moved, both stay INCOMPLETE and OPEN until reconciled.
 */
@Service
public class SubscribeCustomer {

    private final CustomerQueries customers;
    private final PlanQueries plans;
    private final PaymentsApi payments;
    private final SubscriptionRepository subscriptions;
    private final InvoiceRepository invoices;
    private final InvoiceNumbers invoiceNumbers;
    private final IdGenerator ids;
    private final Clock clock;
    private final TransactionOperations transaction;

    public SubscribeCustomer(CustomerQueries customers, PlanQueries plans, PaymentsApi payments,
            SubscriptionRepository subscriptions, InvoiceRepository invoices, InvoiceNumbers invoiceNumbers,
            IdGenerator ids, Clock clock, TransactionOperations transaction) {
        this.customers = customers;
        this.plans = plans;
        this.payments = payments;
        this.subscriptions = subscriptions;
        this.invoices = invoices;
        this.invoiceNumbers = invoiceNumbers;
        this.ids = ids;
        this.clock = clock;
        this.transaction = transaction;
    }

    /**
     * Returns the subscription: ACTIVE if the first period is paid, or INCOMPLETE if the provider gave no answer.
     *
     * @throws NotFoundException with code {@code customer.not_found}, {@code plan.not_found} or
     *         {@code payment_method.not_found}
     * @throws DuplicateException with code {@code subscription.already_live}
     * @throws DomainValidationException with code {@code payment.declined}
     */
    public Subscription subscribe(CustomerId customerId, PlanId planId, PaymentMethodId paymentMethodId) {
        customers.get(customerId);
        Plan plan = plans.get(planId);
        // Built before the card lookup, so an archived plan is refused first.
        Subscription subscription = Subscription.create(ids, clock, customerId, plan, paymentMethodId);
        if (payments.findPaymentMethod(customerId, paymentMethodId).isEmpty()) {
            throw new NotFoundException("payment_method.not_found", "Payment method not found");
        }

        Invoice invoice = transaction.execute(status -> saveNew(subscription, plan));
        if (invoice.total().isZero()) {
            return subscription;
        }

        ChargeResult result = charge(subscription, invoice);
        return switch (result.status()) {
            case SUCCEEDED -> transaction.execute(status -> activate(subscription.id(), invoice.id()));
            case UNKNOWN -> subscription;
            case FAILED -> {
                transaction.executeWithoutResult(status -> abandon(subscription.id(), invoice.id()));
                throw declined(subscription.id(), result);
            }
        };
    }

    /** A free period is paid here, with no charge (schema decision 10). */
    private Invoice saveNew(Subscription subscription, Plan plan) {
        boolean free = plan.price().isZero();
        if (free) {
            subscription.activate();
        }
        // The subscription first: a customer who already has one then uses no invoice number.
        subscriptions.add(subscription);
        Invoice invoice = Invoice.forPeriod(ids, clock, invoiceNumbers.next(), subscription, plan,
                subscription.currentPeriod());
        if (free) {
            invoice.markPaid(clock);
        }
        invoices.add(invoice);
        return invoice;
    }

    private ChargeResult charge(Subscription subscription, Invoice invoice) {
        try {
            return payments.charge(invoice.id(), subscription.customerId(), subscription.paymentMethodId(),
                    invoice.total());
        } catch (NotFoundException | DuplicateException e) {
            // Payments refused before recording an attempt, so nothing was charged: don't leave the customer blocked.
            transaction.executeWithoutResult(status -> abandon(subscription.id(), invoice.id()));
            throw e;
        }
    }

    private Subscription activate(SubscriptionId subscriptionId, InvoiceId invoiceId) {
        Invoice invoice = invoices.findById(invoiceId).orElseThrow();
        Subscription subscription = subscriptions.findById(subscriptionId).orElseThrow();
        invoice.markPaid(clock);
        subscription.activate();
        invoices.update(invoice);
        subscriptions.update(subscription);
        return subscription;
    }

    private void abandon(SubscriptionId subscriptionId, InvoiceId invoiceId) {
        Invoice invoice = invoices.findById(invoiceId).orElseThrow();
        Subscription subscription = subscriptions.findById(subscriptionId).orElseThrow();
        invoice.voidInvoice();
        subscription.expire();
        invoices.update(invoice);
        subscriptions.update(subscription);
    }

    private static DomainValidationException declined(SubscriptionId subscriptionId, ChargeResult result) {
        return new DomainValidationException("payment.declined", "The payment was declined", Map.of(
                "declineCode", result.declineCode(),
                "retryable", result.retryable(),
                "subscriptionId", subscriptionId.value()));
    }
}

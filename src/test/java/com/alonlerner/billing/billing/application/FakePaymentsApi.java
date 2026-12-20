package com.alonlerner.billing.billing.application;

import com.alonlerner.billing.payments.ChargeResult;
import com.alonlerner.billing.payments.PaymentAttemptDetails;
import com.alonlerner.billing.payments.PaymentAttemptId;
import com.alonlerner.billing.payments.PaymentMethodDetails;
import com.alonlerner.billing.payments.PaymentMethodId;
import com.alonlerner.billing.payments.PaymentsApi;
import com.alonlerner.billing.shared.CustomerId;
import com.alonlerner.billing.shared.InvoiceId;
import com.alonlerner.billing.shared.Money;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;

/** Knows the cards a test gives it, and answers charges as the test says. */
class FakePaymentsApi implements PaymentsApi {

    record Charge(InvoiceId invoiceId, CustomerId customerId, PaymentMethodId paymentMethodId, Money amount) {
    }

    static final PaymentAttemptId ATTEMPT =
            new PaymentAttemptId(UUID.fromString("00000000-0000-7000-8000-0000000000f1"));

    final List<Charge> charges = new ArrayList<>();
    Supplier<ChargeResult> answer = () -> new ChargeResult(ATTEMPT, ChargeResult.Status.SUCCEEDED, null, false);
    private final Map<PaymentMethodId, CustomerId> cards = new HashMap<>();

    void addCard(CustomerId owner, PaymentMethodId card) {
        cards.put(card, owner);
    }

    @Override
    public PaymentMethodDetails addPaymentMethod(CustomerId customerId, String token) {
        throw new AssertionError("Subscribing must not add a card");
    }

    @Override
    public Optional<PaymentMethodDetails> findPaymentMethod(CustomerId customerId, PaymentMethodId paymentMethodId) {
        return Optional.ofNullable(cards.get(paymentMethodId))
                .filter(customerId::equals)
                .map(owner -> new PaymentMethodDetails(paymentMethodId, "VISA", "4242", YearMonth.of(2029, 12)));
    }

    final Map<InvoiceId, List<PaymentAttemptDetails>> attempts = new HashMap<>();

    @Override
    public List<PaymentAttemptDetails> attemptsFor(InvoiceId invoiceId) {
        return attempts.getOrDefault(invoiceId, List.of());
    }

    @Override
    public ChargeResult charge(InvoiceId invoiceId, CustomerId customerId, PaymentMethodId paymentMethodId,
            Money amount) {
        charges.add(new Charge(invoiceId, customerId, paymentMethodId, amount));
        return answer.get();
    }
}

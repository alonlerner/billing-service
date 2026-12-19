package com.alonlerner.billing.payments.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.alonlerner.billing.TestcontainersConfiguration;
import com.alonlerner.billing.payments.ChargeResult;
import com.alonlerner.billing.payments.PaymentMethodDetails;
import com.alonlerner.billing.payments.PaymentsApi;
import com.alonlerner.billing.shared.CustomerId;
import com.alonlerner.billing.shared.InvoiceId;
import com.alonlerner.billing.shared.Money;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.support.TransactionTemplate;

/** The real wiring, database and fake provider together. */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
class PaymentsApiIntegrationTest {

    private static final CustomerId CUSTOMER = new CustomerId(UUID.fromString("00000000-0000-7000-8000-0000000000c1"));
    private static final InvoiceId INVOICE =
            new InvoiceId(UUID.fromString("00000000-0000-7000-8000-0000000000e1"));
    private static final Money AMOUNT = Money.of("12.00", "USD");

    @Autowired
    private PaymentsApi payments;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private TransactionTemplate transaction;

    private PaymentMethodDetails card;

    @BeforeEach
    void insertAnInvoiceAndACard() {
        UUID plan = UUID.fromString("00000000-0000-7000-8000-0000000000b1");
        UUID subscription = UUID.fromString("00000000-0000-7000-8000-0000000000d1");
        jdbc.execute("TRUNCATE TABLE customers, plans CASCADE");
        jdbc.update("INSERT INTO customers (id, name, email) VALUES (?, 'Dana Cohen', 'dana@example.com')",
                CUSTOMER.value());
        card = payments.addPaymentMethod(CUSTOMER, "tok_visa");
        jdbc.update("INSERT INTO plans (id, name, price_amount, currency, billing_interval)"
                + " VALUES (?, 'Pro', 12, 'USD', 'MONTH')", plan);
        jdbc.update("""
                INSERT INTO subscriptions (id, customer_id, plan_id, payment_method_id, billing_interval, anchor,
                    period_number, current_period_start, current_period_end, status)
                VALUES (?, ?, ?, ?, 'MONTH', now(), 1, now(), now() + INTERVAL '1 month', 'ACTIVE')
                """, subscription, CUSTOMER.value(), plan, card.id().value());
        jdbc.update("""
                INSERT INTO invoices (id, number, subscription_id, customer_id, period_start, period_end,
                    total_amount, currency, status)
                VALUES (?, 1, ?, ?, now(), now() + INTERVAL '1 month', 12, 'USD', 'OPEN')
                """, INVOICE.value(), subscription, CUSTOMER.value());
    }

    @AfterEach
    void removeRows() {
        jdbc.execute("TRUNCATE TABLE customers, plans CASCADE");
    }

    @Test
    void chargesACardAndRecordsTheAttempt() {
        ChargeResult result = payments.charge(INVOICE, CUSTOMER, card.id(), AMOUNT);

        assertThat(result.status()).isEqualTo(ChargeResult.Status.SUCCEEDED);
        assertThat(payments.findPaymentMethod(CUSTOMER, card.id())).contains(card);
        assertThat(jdbc.queryForObject("SELECT status FROM payment_attempts WHERE id = ?", String.class,
                result.attemptId().value())).isEqualTo("SUCCEEDED");
    }

    @Test
    void refusesToChargeInsideATransaction() {
        assertThatThrownBy(() -> transaction.executeWithoutResult(
                status -> payments.charge(INVOICE, CUSTOMER, card.id(), AMOUNT)))
                .isInstanceOf(IllegalTransactionStateException.class);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM payment_attempts", Integer.class)).isZero();
    }
}

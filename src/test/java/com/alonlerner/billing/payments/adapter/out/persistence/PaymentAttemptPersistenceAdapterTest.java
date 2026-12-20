package com.alonlerner.billing.payments.adapter.out.persistence;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.alonlerner.billing.MutableClock;
import com.alonlerner.billing.TestcontainersConfiguration;
import com.alonlerner.billing.payments.PaymentAttemptId;
import com.alonlerner.billing.payments.PaymentMethodId;
import com.alonlerner.billing.payments.domain.PaymentAttempt;
import com.alonlerner.billing.payments.domain.PaymentAttemptStatus;
import com.alonlerner.billing.platform.persistence.ConstraintViolations;
import com.alonlerner.billing.platform.persistence.JpaAuditingConfig;
import com.alonlerner.billing.shared.DuplicateException;
import com.alonlerner.billing.shared.FakeIdGenerator;
import com.alonlerner.billing.shared.InvalidStateTransitionException;
import com.alonlerner.billing.shared.InvoiceId;
import com.alonlerner.billing.shared.Money;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** Runs without a test transaction, as the adapter is used: each call commits on its own. */
@DataJpaTest
@Transactional(propagation = Propagation.NOT_SUPPORTED)
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import({TestcontainersConfiguration.class, JpaAuditingConfig.class, PaymentAttemptPersistenceAdapter.class})
class PaymentAttemptPersistenceAdapterTest {

    private static final Instant CREATED = Instant.parse("2027-01-31T10:15:30Z");
    private static final Instant LATER = Instant.parse("2027-02-01T08:00:00Z");
    private static final UUID CUSTOMER = UUID.fromString("00000000-0000-7000-8000-0000000000c1");
    private static final UUID PLAN = UUID.fromString("00000000-0000-7000-8000-0000000000b1");
    private static final UUID SUBSCRIPTION = UUID.fromString("00000000-0000-7000-8000-0000000000d1");
    private static final PaymentMethodId CARD =
            new PaymentMethodId(UUID.fromString("00000000-0000-7000-8000-0000000000a1"));
    private static final InvoiceId INVOICE =
            new InvoiceId(UUID.fromString("00000000-0000-7000-8000-0000000000e1"));
    private static final InvoiceId OTHER_INVOICE =
            new InvoiceId(UUID.fromString("00000000-0000-7000-8000-0000000000e2"));

    @TestConfiguration(proxyBeanMethods = false)
    static class AdjustableClock {

        @Bean
        MutableClock clock() {
            return new MutableClock(CREATED);
        }
    }

    private final FakeIdGenerator ids = new FakeIdGenerator();

    @Autowired
    private PaymentAttemptPersistenceAdapter adapter;

    @Autowired
    private MutableClock clock;

    @Autowired
    private JdbcTemplate jdbc;

    /** Written with SQL: payments code never uses billing's classes, even in tests. */
    @BeforeEach
    void insertInvoices() {
        clock.set(CREATED);
        jdbc.update("INSERT INTO customers (id, name, email) VALUES (?, 'Dana Cohen', 'dana@example.com')", CUSTOMER);
        jdbc.update("INSERT INTO plans (id, name, price_amount, currency, billing_interval)"
                + " VALUES (?, 'Pro', 12, 'USD', 'MONTH')", PLAN);
        jdbc.update("INSERT INTO payment_methods (id, customer_id, token, brand, last4, expiry_month)"
                + " VALUES (?, ?, 'pm_visa_1', 'VISA', '4242', DATE '2029-01-01')", CARD.value(), CUSTOMER);
        jdbc.update("""
                INSERT INTO subscriptions (id, customer_id, plan_id, payment_method_id, billing_interval, anchor,
                    period_number, current_period_start, current_period_end, status)
                VALUES (?, ?, ?, ?, 'MONTH', now(), 1, now(), now() + INTERVAL '1 month', 'ACTIVE')
                """, SUBSCRIPTION, CUSTOMER, PLAN, CARD.value());
        insertInvoice(INVOICE, 1);
        insertInvoice(OTHER_INVOICE, 2);
    }

    /** Nothing is rolled back, so remove the rows. CASCADE reaches everything that refers to them. */
    @AfterEach
    void removeRows() {
        jdbc.execute("TRUNCATE TABLE customers, plans CASCADE");
    }

    @Test
    void savesAndLoadsAPendingAttempt() {
        PaymentAttempt attempt = newAttempt(INVOICE, 1);

        adapter.add(attempt);

        assertThat(adapter.findById(attempt.id())).hasValueSatisfying(loaded -> {
            assertThat(loaded.invoiceId()).isEqualTo(INVOICE);
            assertThat(loaded.paymentMethodId()).isEqualTo(CARD);
            assertThat(loaded.amount()).isEqualTo(Money.of("12.00", "USD"));
            assertThat(loaded.attemptNumber()).isEqualTo(1);
            assertThat(loaded.status()).isEqualTo(PaymentAttemptStatus.PENDING);
            assertThat(loaded.retryable()).isNull();
            assertThat(loaded.completedAt()).isNull();
            assertThat(loaded.createdAt()).isEqualTo(CREATED);
        });
    }

    @Test
    void findsNothingForAnUnknownId() {
        assertThat(adapter.findById(new PaymentAttemptId(UUID.fromString("00000000-0000-7000-8000-00000000ffff"))))
                .isEmpty();
    }

    @ParameterizedTest
    @EnumSource(mode = EnumSource.Mode.EXCLUDE, names = "PENDING")
    void savesEachOutcome(PaymentAttemptStatus outcome) {
        PaymentAttempt attempt = newAttempt(INVOICE, 1);
        adapter.add(attempt);
        clock.set(LATER);

        finish(attempt, outcome);
        adapter.update(attempt);

        PaymentAttempt loaded = adapter.findById(attempt.id()).orElseThrow();
        assertThat(loaded.status()).isEqualTo(outcome);
        assertThat(loaded.providerReference()).isEqualTo(attempt.providerReference());
        assertThat(loaded.declineCode()).isEqualTo(attempt.declineCode());
        assertThat(loaded.retryable()).isEqualTo(attempt.retryable());
        assertThat(loaded.completedAt()).isEqualTo(LATER);
        Map<String, Object> row = jdbc.queryForMap("SELECT updated_at, version FROM payment_attempts");
        assertThat(((Timestamp) row.get("updated_at")).toInstant()).isEqualTo(LATER);
        assertThat(row.get("version")).isEqualTo(1L);
    }

    @Test
    void reportsTheHighestAttemptNumberOfTheInvoice() {
        assertThat(adapter.highestAttemptNumber(INVOICE)).isZero();

        addFinished(INVOICE, 1, PaymentAttemptStatus.FAILED);
        addFinished(INVOICE, 2, PaymentAttemptStatus.FAILED);

        assertThat(adapter.highestAttemptNumber(INVOICE)).isEqualTo(2);
        assertThat(adapter.highestAttemptNumber(OTHER_INVOICE)).isZero();
    }

    @Test
    void findsTheAttemptsOfAnInvoiceInNumberOrder() {
        // Stored out of order, so the order comes from the query. Only the last may be unresolved.
        addFinished(INVOICE, 2, PaymentAttemptStatus.FAILED);
        addFinished(INVOICE, 1, PaymentAttemptStatus.FAILED);
        addFinished(INVOICE, 3, PaymentAttemptStatus.PENDING);
        addFinished(OTHER_INVOICE, 1, PaymentAttemptStatus.FAILED);

        assertThat(adapter.findByInvoiceId(INVOICE))
                .extracting(PaymentAttempt::attemptNumber)
                .containsExactly(1, 2, 3);
    }

    @ParameterizedTest
    @EnumSource(names = {"PENDING", "UNKNOWN"})
    void refusesANewAttemptWhileOneIsUnresolved(PaymentAttemptStatus unresolved) {
        addFinished(INVOICE, 1, unresolved);

        assertRefused(newAttempt(INVOICE, 2), "payment.attempt_in_progress");
    }

    @Test
    void refusesANewAttemptOnAPaidInvoice() {
        addFinished(INVOICE, 1, PaymentAttemptStatus.SUCCEEDED);

        assertRefused(newAttempt(INVOICE, 2), "payment.invoice_already_paid");
    }

    @Test
    void refusesASecondAttemptWithTheSameNumber() {
        addFinished(INVOICE, 1, PaymentAttemptStatus.FAILED);

        assertRefused(newAttempt(INVOICE, 1), "payment.attempt_in_progress");
    }

    @Test
    void allowsANewAttemptAfterADeclineAndForAnotherInvoice() {
        addFinished(INVOICE, 1, PaymentAttemptStatus.FAILED);
        PaymentAttempt retry = newAttempt(INVOICE, 2);
        PaymentAttempt elsewhere = newAttempt(OTHER_INVOICE, 1);

        adapter.add(retry);
        adapter.add(elsewhere);

        assertThat(adapter.findById(retry.id())).isPresent();
        assertThat(adapter.findById(elsewhere.id())).isPresent();
    }

    @Test
    void neverOverwritesAnOutcome() {
        PaymentAttempt attempt = newAttempt(INVOICE, 1);
        adapter.add(attempt);
        PaymentAttempt stale = adapter.findById(attempt.id()).orElseThrow();
        finish(attempt, PaymentAttemptStatus.SUCCEEDED);
        adapter.update(attempt);
        finish(stale, PaymentAttemptStatus.FAILED);

        assertThatThrownBy(() -> adapter.update(stale))
                .isInstanceOfSatisfying(InvalidStateTransitionException.class,
                        e -> assertThat(e.code()).isEqualTo("payment.attempt_not_pending"));
        assertThat(adapter.findById(attempt.id()).orElseThrow().status())
                .isEqualTo(PaymentAttemptStatus.SUCCEEDED);
    }

    @Test
    void refusesACardThatDoesNotExist() {
        PaymentMethodId unknown = new PaymentMethodId(UUID.fromString("00000000-0000-7000-8000-00000000ffff"));
        PaymentAttempt attempt =
                PaymentAttempt.create(ids, clock, INVOICE, unknown, Money.of("12", "USD"), 1);

        assertThatThrownBy(() -> adapter.add(attempt))
                .isInstanceOfSatisfying(DataIntegrityViolationException.class, e -> assertThat(
                        ConstraintViolations.violates(e, "fk_payment_attempts_payment_method")).isTrue());
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "status = 'SUCCEEDED', completed_at = now() | ck_payment_attempts_provider_reference",
            "status = 'FAILED', completed_at = now(), retryable = TRUE | ck_payment_attempts_decline_code",
            "status = 'FAILED', completed_at = now(), decline_code = 'x' | ck_payment_attempts_retryable",
            "status = 'UNKNOWN' | ck_payment_attempts_completed_at",
            "completed_at = now() | ck_payment_attempts_completed_at",
            "amount = 0 | ck_payment_attempts_amount_positive",
            "attempt_number = 0 | ck_payment_attempts_attempt_number"})
    void theDatabaseRejectsAnInconsistentRow(String assignment, String constraint) {
        adapter.add(newAttempt(INVOICE, 1));

        assertThatThrownBy(() -> jdbc.update("UPDATE payment_attempts SET " + assignment))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining(constraint);
    }

    private void insertInvoice(InvoiceId id, int number) {
        // A month apart, as only one live invoice per period is allowed.
        jdbc.update("""
                INSERT INTO invoices (id, number, subscription_id, customer_id, period_start, period_end,
                    total_amount, currency, status)
                VALUES (?, ?, ?, ?, now() + make_interval(months => ?), now() + make_interval(months => ?),
                    12, 'USD', 'OPEN')
                """, id.value(), number, SUBSCRIPTION, CUSTOMER, number, number + 1);
    }

    private PaymentAttempt newAttempt(InvoiceId invoiceId, int number) {
        return PaymentAttempt.create(ids, clock, invoiceId, CARD, Money.of("12", "USD"), number);
    }

    private void addFinished(InvoiceId invoiceId, int number, PaymentAttemptStatus status) {
        PaymentAttempt attempt = newAttempt(invoiceId, number);
        adapter.add(attempt);
        if (status != PaymentAttemptStatus.PENDING) {
            finish(attempt, status);
            adapter.update(attempt);
        }
    }

    private void finish(PaymentAttempt attempt, PaymentAttemptStatus outcome) {
        switch (outcome) {
            case SUCCEEDED -> attempt.succeed(clock, "ch_1");
            case FAILED -> attempt.fail(clock, "insufficient_funds", true);
            case UNKNOWN -> attempt.markUnknown(clock);
            case PENDING -> throw new IllegalArgumentException("PENDING is not an outcome");
        }
    }

    private void assertRefused(PaymentAttempt attempt, String code) {
        assertThatThrownBy(() -> adapter.add(attempt))
                .isInstanceOfSatisfying(DuplicateException.class, e -> assertThat(e.code()).isEqualTo(code));
    }
}

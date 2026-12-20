package com.alonlerner.billing.billing.adapter.out.persistence;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.alonlerner.billing.MutableClock;
import com.alonlerner.billing.TestcontainersConfiguration;
import com.alonlerner.billing.billing.domain.BillingInterval;
import com.alonlerner.billing.billing.domain.BillingPeriod;
import com.alonlerner.billing.billing.domain.Invoice;
import com.alonlerner.billing.billing.domain.InvoiceLine;
import com.alonlerner.billing.billing.domain.InvoiceStatus;
import com.alonlerner.billing.billing.domain.Plan;
import com.alonlerner.billing.billing.domain.Subscription;
import com.alonlerner.billing.payments.PaymentMethodId;
import com.alonlerner.billing.platform.persistence.ConstraintViolations;
import com.alonlerner.billing.platform.persistence.JpaAuditingConfig;
import com.alonlerner.billing.shared.CursorPage;
import com.alonlerner.billing.shared.CustomerId;
import com.alonlerner.billing.shared.DuplicateException;
import com.alonlerner.billing.shared.FakeIdGenerator;
import com.alonlerner.billing.shared.InvoiceId;
import com.alonlerner.billing.shared.Money;
import jakarta.persistence.EntityManagerFactory;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.IntStream;
import org.hibernate.SessionFactory;
import org.hibernate.stat.Statistics;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.jpa.test.autoconfigure.TestEntityManager;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;

@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import({TestcontainersConfiguration.class, JpaAuditingConfig.class, SubscriptionPersistenceAdapter.class,
        InvoicePersistenceAdapter.class})
class InvoicePersistenceAdapterTest {

    private static final Instant CREATED = Instant.parse("2027-01-31T10:15:30Z");
    private static final Instant LATER = Instant.parse("2027-02-01T08:00:00Z");
    private static final CustomerId CUSTOMER = new CustomerId(UUID.fromString("00000000-0000-7000-8000-0000000000c1"));
    private static final CustomerId OTHER_CUSTOMER =
            new CustomerId(UUID.fromString("00000000-0000-7000-8000-0000000000c2"));
    private static final PaymentMethodId CARD =
            new PaymentMethodId(UUID.fromString("00000000-0000-7000-8000-0000000000a1"));

    @TestConfiguration(proxyBeanMethods = false)
    static class AdjustableClock {

        @Bean
        MutableClock clock() {
            return new MutableClock(CREATED);
        }
    }

    private final FakeIdGenerator ids = new FakeIdGenerator();

    @Autowired
    private InvoicePersistenceAdapter adapter;

    @Autowired
    private SubscriptionPersistenceAdapter subscriptions;

    @Autowired
    private MutableClock clock;

    @Autowired
    private TestEntityManager entityManager;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private EntityManagerFactory entityManagerFactory;

    private Plan plan;
    private Subscription subscription;

    @BeforeEach
    void insertASubscription() {
        clock.set(CREATED);
        plan = Plan.create(ids, clock, "Pro", Money.of("12", "USD"), BillingInterval.MONTH);
        jdbc.update("INSERT INTO customers (id, name, email) VALUES (?, 'Dana Cohen', 'dana@example.com')",
                CUSTOMER.value());
        jdbc.update("INSERT INTO customers (id, name, email) VALUES (?, 'Noa Levi', 'noa@example.com')",
                OTHER_CUSTOMER.value());
        jdbc.update("INSERT INTO plans (id, name, price_amount, currency, billing_interval)"
                + " VALUES (?, 'Pro', 12, 'USD', 'MONTH')", plan.id().value());
        jdbc.update("INSERT INTO payment_methods (id, customer_id, token, brand, last4, expiry_month)"
                + " VALUES (?, ?, 'pm_visa_1', 'VISA', '4242', DATE '2029-01-01')", CARD.value(), CUSTOMER.value());
        subscription = Subscription.create(ids, clock, CUSTOMER, plan, CARD);
        subscriptions.add(subscription);
    }

    @Test
    void savesAndLoadsAnInvoiceWithItsLinesInOrder() {
        List<InvoiceLine> lines = List.of(line("Zeta", "12.00"), line("Alpha", "-2.50"), line("Mid", "0.10"));
        Invoice invoice = invoice(CUSTOMER, lines, "9.60");

        adapter.add(invoice);
        entityManager.clear();

        assertThat(adapter.findById(invoice.id())).hasValueSatisfying(loaded -> {
            assertThat(loaded.number()).isEqualTo(invoice.number());
            assertThat(loaded.subscriptionId()).isEqualTo(subscription.id());
            assertThat(loaded.customerId()).isEqualTo(CUSTOMER);
            assertThat(loaded.period()).isEqualTo(subscription.currentPeriod());
            assertThat(loaded.lines()).containsExactlyElementsOf(lines);
            assertThat(loaded.total()).isEqualTo(Money.of("9.60", "USD"));
            assertThat(loaded.status()).isEqualTo(InvoiceStatus.OPEN);
            assertThat(loaded.paidAt()).isNull();
            assertThat(loaded.createdAt()).isEqualTo(CREATED);
        });
    }

    @Test
    void findsNothingForAnUnknownId() {
        assertThat(adapter.findById(new InvoiceId(UUID.fromString("00000000-0000-7000-8000-00000000ffff"))))
                .isEmpty();
    }

    @Test
    void handsOutIncreasingNumbers() {
        long first = adapter.next();

        assertThat(first).isPositive();
        assertThat(adapter.next()).isGreaterThan(first);
    }

    @Test
    void savesAPaymentWithoutTouchingTheLines() {
        Invoice invoice = newInvoice();
        adapter.add(invoice);
        entityManager.clear();
        clock.set(LATER);

        Invoice loaded = adapter.findById(invoice.id()).orElseThrow();
        loaded.markPaid(clock);
        adapter.update(loaded);
        entityManager.clear();

        Map<String, Object> row = jdbc.queryForMap(
                "SELECT status, paid_at, updated_at, version FROM invoices WHERE id = ?", invoice.id().value());
        assertThat(row.get("status")).isEqualTo("PAID");
        assertThat(((Timestamp) row.get("paid_at")).toInstant()).isEqualTo(LATER);
        assertThat(((Timestamp) row.get("updated_at")).toInstant()).isEqualTo(LATER);
        assertThat(row.get("version")).isEqualTo(1L);
        assertThat(adapter.findById(invoice.id()).orElseThrow().lines()).isEqualTo(invoice.lines());
    }

    @Test
    void refusesASecondInvoiceForAPeriod() {
        adapter.add(newInvoice());

        assertThatThrownBy(() -> adapter.add(newInvoice()))
                .isInstanceOfSatisfying(DuplicateException.class,
                        e -> assertThat(e.code()).isEqualTo("invoice.period_already_billed"));
    }

    @Test
    void allowsAVoidedPeriodToBeBilledAgain() {
        Invoice voided = newInvoice();
        adapter.add(voided);
        voided.voidInvoice();
        adapter.update(voided);
        Invoice reissued = newInvoice();

        adapter.add(reissued);
        entityManager.clear();

        assertThat(adapter.findById(reissued.id())).isPresent();
        assertThat(adapter.findById(voided.id()).orElseThrow().status()).isEqualTo(InvoiceStatus.VOID);
    }

    @Test
    void refusesACustomerWhoIsNotTheSubscriptions() {
        Invoice invoice = invoice(OTHER_CUSTOMER, List.of(line("Pro", "12.00")), "12.00");

        assertThatThrownBy(() -> adapter.add(invoice))
                .isInstanceOfSatisfying(DataIntegrityViolationException.class, e -> assertThat(
                        ConstraintViolations.violates(e, "fk_invoices_subscription_customer")).isTrue());
    }

    @Test
    void failsLoudlyWhenTheStoredTotalIsNotTheSumOfTheLines() {
        Invoice invoice = newInvoice();
        adapter.add(invoice);
        jdbc.update("UPDATE invoices SET total_amount = 11.99");
        entityManager.clear();

        assertThatThrownBy(() -> adapter.findById(invoice.id())).isInstanceOf(IllegalStateException.class);
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "status = 'PAID'           | ck_invoices_paid_at",
            "paid_at = now()           | ck_invoices_paid_at",
            "status = 'DRAFT'          | ck_invoices_status",
            "total_amount = -0.01      | ck_invoices_total_non_negative",
            "period_end = period_start | ck_invoices_period_order"})
    void theDatabaseRejectsAnInconsistentRow(String assignment, String constraint) {
        adapter.add(newInvoice());

        assertThatThrownBy(() -> jdbc.update("UPDATE invoices SET " + assignment))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining(constraint);
    }

    @Test
    void listsACustomersInvoicesNewestFirstInPages() {
        List<Invoice> invoices = addInvoices(3);

        CursorPage<Invoice> first = adapter.listByCustomer(CUSTOMER, null, 2);
        CursorPage<Invoice> last = adapter.listByCustomer(CUSTOMER, first.items().getLast().id(), 2);

        assertThat(first.items()).containsExactly(invoices.get(2), invoices.get(1));
        assertThat(first.hasMore()).isTrue();
        assertThat(last.items()).containsExactly(invoices.get(0));
        assertThat(last.hasMore()).isFalse();
    }

    @Test
    void reportsNoMoreWhenThePageIsExactlyFull() {
        addInvoices(2);

        assertThat(adapter.listByCustomer(CUSTOMER, null, 2).hasMore()).isFalse();
    }

    @Test
    void leavesOutOtherCustomersInvoices() {
        List<Invoice> mine = addInvoices(1);
        PaymentMethodId otherCard = new PaymentMethodId(UUID.fromString("00000000-0000-7000-8000-0000000000a2"));
        jdbc.update("INSERT INTO payment_methods (id, customer_id, token, brand, last4, expiry_month)"
                + " VALUES (?, ?, 'pm_visa_2', 'VISA', '4242', DATE '2029-01-01')",
                otherCard.value(), OTHER_CUSTOMER.value());
        Subscription theirs = Subscription.create(ids, clock, OTHER_CUSTOMER, plan, otherCard);
        subscriptions.add(theirs);
        adapter.add(Invoice.forPeriod(ids, clock, adapter.next(), theirs, plan, theirs.currentPeriod()));

        assertThat(adapter.listByCustomer(CUSTOMER, null, 10).items()).isEqualTo(mine);
    }

    @Test
    void loadsAPageAndItsLinesInTwoQueries() {
        addInvoices(5);
        entityManager.clear();
        Statistics statistics = entityManagerFactory.unwrap(SessionFactory.class).getStatistics();
        statistics.setStatisticsEnabled(true);
        statistics.clear();
        try {
            CursorPage<Invoice> page = adapter.listByCustomer(CUSTOMER, null, 5);

            assertThat(page.items()).hasSize(5).allSatisfy(invoice -> assertThat(invoice.lines()).hasSize(1));
            assertThat(statistics.getPrepareStatementCount()).isEqualTo(2);
        } finally {
            statistics.setStatisticsEnabled(false);
        }
    }

    /** One invoice for each of the first periods, oldest first. */
    private List<Invoice> addInvoices(int count) {
        List<Invoice> invoices = IntStream.rangeClosed(1, count)
                .mapToObj(number -> Invoice.forPeriod(ids, clock, adapter.next(), subscription, plan,
                        BillingPeriod.of(CREATED, BillingInterval.MONTH, number)))
                .toList();
        invoices.forEach(adapter::add);
        return invoices;
    }

    private Invoice newInvoice() {
        return Invoice.forPeriod(ids, clock, adapter.next(), subscription, plan, subscription.currentPeriod());
    }

    /** Built through restore, the only public way to choose the lines and the customer. */
    private Invoice invoice(CustomerId customerId, List<InvoiceLine> lines, String total) {
        BillingPeriod period = subscription.currentPeriod();
        return Invoice.restore(new InvoiceId(ids.newId()), adapter.next(), subscription.id(), customerId, period,
                lines, Money.of(total, "USD"), InvoiceStatus.OPEN, null, CREATED);
    }

    private static InvoiceLine line(String description, String amount) {
        return new InvoiceLine(description, Money.of(amount, "USD"));
    }
}

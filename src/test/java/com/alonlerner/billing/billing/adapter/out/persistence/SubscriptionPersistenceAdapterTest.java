package com.alonlerner.billing.billing.adapter.out.persistence;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.alonlerner.billing.MutableClock;
import com.alonlerner.billing.TestcontainersConfiguration;
import com.alonlerner.billing.billing.domain.BillingInterval;
import com.alonlerner.billing.billing.domain.BillingPeriod;
import com.alonlerner.billing.billing.domain.Plan;
import com.alonlerner.billing.billing.domain.Subscription;
import com.alonlerner.billing.billing.domain.SubscriptionId;
import com.alonlerner.billing.billing.domain.SubscriptionStatus;
import com.alonlerner.billing.payments.PaymentMethodId;
import com.alonlerner.billing.platform.persistence.ConstraintViolations;
import com.alonlerner.billing.platform.persistence.JpaAuditingConfig;
import com.alonlerner.billing.shared.CustomerId;
import com.alonlerner.billing.shared.DuplicateException;
import com.alonlerner.billing.shared.FakeIdGenerator;
import com.alonlerner.billing.shared.Money;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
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
@Import({TestcontainersConfiguration.class, JpaAuditingConfig.class, SubscriptionPersistenceAdapter.class})
class SubscriptionPersistenceAdapterTest {

    private static final Instant CREATED = Instant.parse("2027-01-31T10:15:30.123456Z");
    private static final Instant LATER = Instant.parse("2027-02-01T08:00:00Z");
    private static final CustomerId CUSTOMER = new CustomerId(UUID.fromString("00000000-0000-7000-8000-0000000000c1"));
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
    private SubscriptionPersistenceAdapter adapter;

    @Autowired
    private MutableClock clock;

    @Autowired
    private TestEntityManager entityManager;

    @Autowired
    private JdbcTemplate jdbc;

    private Plan plan;

    @BeforeEach
    void insertWhatASubscriptionRefersTo() {
        clock.set(CREATED);
        plan = Plan.create(ids, clock, "Pro", Money.of("12", "USD"), BillingInterval.MONTH);
        jdbc.update("INSERT INTO customers (id, name, email) VALUES (?, 'Dana Cohen', 'dana@example.com')",
                CUSTOMER.value());
        jdbc.update("INSERT INTO plans (id, name, price_amount, currency, billing_interval)"
                + " VALUES (?, 'Pro', 12, 'USD', 'MONTH')", plan.id().value());
        jdbc.update("INSERT INTO payment_methods (id, customer_id, token, brand, last4, expiry_month)"
                + " VALUES (?, ?, 'pm_visa_1', 'VISA', '4242', DATE '2029-01-01')", CARD.value(), CUSTOMER.value());
    }

    @Test
    void savesAndLoadsASubscription() {
        Subscription subscription = newSubscription();

        adapter.add(subscription);
        entityManager.clear();

        assertThat(adapter.findById(subscription.id())).hasValueSatisfying(loaded -> {
            assertThat(loaded.customerId()).isEqualTo(CUSTOMER);
            assertThat(loaded.planId()).isEqualTo(plan.id());
            assertThat(loaded.paymentMethodId()).isEqualTo(CARD);
            assertThat(loaded.interval()).isEqualTo(BillingInterval.MONTH);
            assertThat(loaded.anchor()).isEqualTo(CREATED);
            assertThat(loaded.periodNumber()).isEqualTo(1);
            assertThat(loaded.currentPeriod())
                    .isEqualTo(new BillingPeriod(CREATED, Instant.parse("2027-02-28T10:15:30.123456Z")));
            assertThat(loaded.status()).isEqualTo(SubscriptionStatus.INCOMPLETE);
            assertThat(loaded.isCancelAtPeriodEnd()).isFalse();
            assertThat(loaded.canceledAt()).isNull();
            assertThat(loaded.createdAt()).isEqualTo(CREATED);
        });
    }

    @Test
    void findsNothingForAnUnknownId() {
        assertThat(adapter.findById(new SubscriptionId(UUID.fromString("00000000-0000-7000-8000-00000000ffff"))))
                .isEmpty();
    }

    @Test
    void savesAChangeOfStatusAndBumpsTheVersion() {
        Subscription subscription = newSubscription();
        adapter.add(subscription);
        clock.set(LATER);

        subscription.activate();
        subscription.cancelAtPeriodEnd();
        adapter.update(subscription);
        entityManager.clear();

        Map<String, Object> row = jdbc.queryForMap(
                "SELECT status, cancel_at_period_end, updated_at, version FROM subscriptions WHERE id = ?",
                subscription.id().value());
        assertThat(row.get("status")).isEqualTo("ACTIVE");
        assertThat(row.get("cancel_at_period_end")).isEqualTo(true);
        assertThat(((Timestamp) row.get("updated_at")).toInstant()).isEqualTo(LATER);
        assertThat(row.get("version")).isEqualTo(1L);
    }

    @ParameterizedTest
    @CsvSource({"false", "true"})
    void refusesASecondLiveSubscriptionForACustomer(boolean firstIsActive) {
        Subscription first = newSubscription();
        adapter.add(first);
        if (firstIsActive) {
            first.activate();
            adapter.update(first);
        }

        assertThatThrownBy(() -> adapter.add(newSubscription()))
                .isInstanceOfSatisfying(DuplicateException.class,
                        e -> assertThat(e.code()).isEqualTo("subscription.already_live"));
    }

    @Test
    void allowsANewSubscriptionAfterACanceledAndAnExpiredOne() {
        Subscription canceled = newSubscription();
        adapter.add(canceled);
        canceled.activate();
        clock.set(LATER);
        canceled.cancelNow(clock);
        adapter.update(canceled);
        Subscription expired = newSubscription();
        adapter.add(expired);
        expired.expire();
        adapter.update(expired);
        Subscription current = newSubscription();

        adapter.add(current);
        entityManager.clear();

        assertThat(adapter.findById(current.id())).isPresent();
        assertThat(adapter.findById(canceled.id()))
                .hasValueSatisfying(loaded -> assertThat(loaded.canceledAt()).isEqualTo(LATER));
    }

    @Test
    void refusesACardThatDoesNotExist() {
        PaymentMethodId unknown = new PaymentMethodId(UUID.fromString("00000000-0000-7000-8000-00000000ffff"));
        Subscription subscription = Subscription.create(ids, clock, CUSTOMER, plan, unknown);

        assertThatThrownBy(() -> adapter.add(subscription))
                .isInstanceOfSatisfying(DataIntegrityViolationException.class, e -> assertThat(
                        ConstraintViolations.violates(e, "fk_subscriptions_payment_method")).isTrue());
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "status = 'CANCELED'                         | ck_subscriptions_canceled_at",
            "canceled_at = now()                         | ck_subscriptions_canceled_at",
            "cancel_at_period_end = TRUE                 | ck_subscriptions_cancel_at_period_end",
            "status = 'PAST_DUE'                         | ck_subscriptions_status",
            "period_number = 0                           | ck_subscriptions_period_number",
            "current_period_end = current_period_start   | ck_subscriptions_period_order"})
    void theDatabaseRejectsAnInconsistentRow(String assignment, String constraint) {
        adapter.add(newSubscription());

        assertThatThrownBy(() -> jdbc.update("UPDATE subscriptions SET " + assignment))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining(constraint);
    }

    private Subscription newSubscription() {
        return Subscription.create(ids, clock, CUSTOMER, plan, CARD);
    }
}

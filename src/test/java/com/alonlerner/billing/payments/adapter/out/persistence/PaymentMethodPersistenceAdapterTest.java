package com.alonlerner.billing.payments.adapter.out.persistence;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.alonlerner.billing.TestcontainersConfiguration;
import com.alonlerner.billing.payments.PaymentMethodId;
import com.alonlerner.billing.payments.domain.CardBrand;
import com.alonlerner.billing.payments.domain.PaymentMethod;
import com.alonlerner.billing.platform.persistence.JpaAuditingConfig;
import com.alonlerner.billing.shared.CustomerId;
import com.alonlerner.billing.shared.DuplicateException;
import com.alonlerner.billing.shared.FakeIdGenerator;
import java.sql.Date;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.ZoneOffset;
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
@Import({TestcontainersConfiguration.class, JpaAuditingConfig.class, PaymentMethodPersistenceAdapter.class})
class PaymentMethodPersistenceAdapterTest {

    /** The domain sets created_at; auditing sets updated_at from the Clock bean. Different times show which is which. */
    private static final Instant CREATED = Instant.parse("2026-12-18T10:15:30Z");
    private static final Instant NOW = Instant.parse("2026-12-19T08:00:00Z");
    private static final CustomerId CUSTOMER = new CustomerId(UUID.fromString("00000000-0000-7000-8000-0000000000aa"));
    private static final YearMonth EXPIRY = YearMonth.of(2028, 2);

    @TestConfiguration(proxyBeanMethods = false)
    static class FixedClock {

        @Bean
        Clock clock() {
            return Clock.fixed(NOW, ZoneOffset.UTC);
        }
    }

    private final Clock creationClock = Clock.fixed(CREATED, ZoneOffset.UTC);
    private final FakeIdGenerator ids = new FakeIdGenerator();

    @Autowired
    private PaymentMethodPersistenceAdapter adapter;

    @Autowired
    private TestEntityManager entityManager;

    @Autowired
    private JdbcTemplate jdbc;

    /** Written with SQL: payments code never uses billing's classes, even in tests. */
    @BeforeEach
    void insertCustomer() {
        jdbc.update("INSERT INTO customers (id, name, email) VALUES (?, 'Dana Cohen', 'dana@example.com')",
                CUSTOMER.value());
    }

    @Test
    void savesAndLoadsAPaymentMethod() {
        PaymentMethod card = newCard(CUSTOMER, "pm_visa_1");

        adapter.add(card);
        entityManager.clear();

        assertThat(adapter.findById(card.id())).hasValueSatisfying(loaded -> {
            assertThat(loaded.id()).isEqualTo(card.id());
            assertThat(loaded.customerId()).isEqualTo(CUSTOMER);
            assertThat(loaded.token()).isEqualTo("pm_visa_1");
            assertThat(loaded.brand()).isEqualTo(CardBrand.VISA);
            assertThat(loaded.last4()).isEqualTo("0042");
            assertThat(loaded.expiry()).isEqualTo(EXPIRY);
            assertThat(loaded.createdAt()).isEqualTo(CREATED);
        });
    }

    @Test
    void storesExpiryAsTheFirstDayOfTheMonthAndSetsAuditColumns() {
        PaymentMethod card = newCard(CUSTOMER, "pm_visa_1");

        adapter.add(card);

        Map<String, Object> row = jdbc.queryForMap(
                "SELECT expiry_month, created_at, updated_at, version FROM payment_methods WHERE id = ?",
                card.id().value());
        assertThat(((Date) row.get("expiry_month")).toLocalDate()).isEqualTo(LocalDate.of(2028, 2, 1));
        assertThat(((Timestamp) row.get("created_at")).toInstant()).isEqualTo(CREATED);
        assertThat(((Timestamp) row.get("updated_at")).toInstant()).isEqualTo(NOW);
        assertThat(row.get("version")).isEqualTo(0L);
    }

    @Test
    void findsNothingForAnUnknownId() {
        assertThat(adapter.findById(new PaymentMethodId(UUID.fromString("00000000-0000-7000-8000-00000000ffff"))))
                .isEmpty();
    }

    @Test
    void rejectsATokenThatAnotherPaymentMethodHas() {
        CustomerId otherCustomer = new CustomerId(UUID.fromString("00000000-0000-7000-8000-0000000000bb"));
        jdbc.update("INSERT INTO customers (id, name, email) VALUES (?, 'Noa Levi', 'noa@example.com')",
                otherCustomer.value());
        adapter.add(newCard(CUSTOMER, "pm_visa_1"));

        assertThatThrownBy(() -> adapter.add(newCard(otherCustomer, "pm_visa_1")))
                .isInstanceOfSatisfying(DuplicateException.class,
                        e -> assertThat(e.code()).isEqualTo("payment_method.duplicate"))
                .hasMessageNotContaining("pm_visa_1");
    }

    @Test
    void leavesAnUnknownCustomerUntranslated() {
        CustomerId unknown = new CustomerId(UUID.fromString("00000000-0000-7000-8000-0000000000cc"));

        assertThatThrownBy(() -> adapter.add(newCard(unknown, "pm_visa_1")))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("fk_payment_methods_customer");
    }

    /** The database rejects bad rows that bypass the domain, such as a manual fix. */
    @ParameterizedTest
    @CsvSource({
            "DINERS, 4242, 2028-02-01, ck_payment_methods_brand",
            "VISA,   424,  2028-02-01, ck_payment_methods_last4",
            "VISA,   42a4, 2028-02-01, ck_payment_methods_last4",
            "VISA,   4242, 2028-02-15, ck_payment_methods_expiry_first_of_month"})
    void rejectsRowsThatBreakACheckConstraint(String brand, String last4, LocalDate expiryMonth, String constraint) {
        assertThatThrownBy(() -> jdbc.update("""
                INSERT INTO payment_methods (id, customer_id, token, brand, last4, expiry_month)
                VALUES (?, ?, 'pm_manual', ?, ?, ?)""",
                ids.newId(), CUSTOMER.value(), brand, last4, expiryMonth))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining(constraint);
    }

    private PaymentMethod newCard(CustomerId customer, String token) {
        return PaymentMethod.create(ids, creationClock, customer, token, CardBrand.VISA, "0042", EXPIRY);
    }
}

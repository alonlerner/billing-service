package com.alonlerner.billing.billing.adapter.out.persistence;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.alonlerner.billing.TestcontainersConfiguration;
import com.alonlerner.billing.billing.domain.Customer;
import com.alonlerner.billing.platform.persistence.JpaAuditingConfig;
import com.alonlerner.billing.shared.CustomerId;
import com.alonlerner.billing.shared.DuplicateException;
import com.alonlerner.billing.shared.Email;
import com.alonlerner.billing.shared.FakeIdGenerator;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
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
@Import({TestcontainersConfiguration.class, JpaAuditingConfig.class, CustomerPersistenceAdapter.class})
class CustomerPersistenceAdapterTest {

    /** The domain sets created_at; auditing sets updated_at from the Clock bean. Different times show which is which. */
    private static final Instant CREATED = Instant.parse("2026-01-31T10:15:30Z");
    private static final Instant NOW = Instant.parse("2026-02-01T08:00:00Z");

    @TestConfiguration(proxyBeanMethods = false)
    static class FixedClock {

        @Bean
        Clock clock() {
            return Clock.fixed(NOW, ZoneOffset.UTC);
        }
    }

    private final Clock creationClock = Clock.fixed(CREATED, ZoneOffset.UTC);

    @Autowired
    private CustomerPersistenceAdapter adapter;

    @Autowired
    private TestEntityManager entityManager;

    @Autowired
    private JdbcTemplate jdbc;

    @Test
    void savesAndLoadsACustomer() {
        Customer customer = newCustomer(new FakeIdGenerator(), "dana@example.com");

        adapter.add(customer);
        entityManager.clear();

        assertThat(adapter.findById(customer.id())).hasValueSatisfying(loaded -> {
            assertThat(loaded.id()).isEqualTo(customer.id());
            assertThat(loaded.name()).isEqualTo("Dana Cohen");
            assertThat(loaded.email()).isEqualTo(Email.of("dana@example.com"));
            assertThat(loaded.createdAt()).isEqualTo(CREATED);
        });
    }

    @Test
    void setsUpdatedAtFromTheClockAndStartsTheVersionAtZero() {
        Customer customer = newCustomer(new FakeIdGenerator(), "dana@example.com");

        adapter.add(customer);

        Map<String, Object> row = jdbc.queryForMap(
                "SELECT created_at, updated_at, version FROM customers WHERE id = ?", customer.id().value());
        assertThat(((Timestamp) row.get("created_at")).toInstant()).isEqualTo(CREATED);
        assertThat(((Timestamp) row.get("updated_at")).toInstant()).isEqualTo(NOW);
        assertThat(row.get("version")).isEqualTo(0L);
    }

    @Test
    void findsNothingForAnUnknownId() {
        assertThat(adapter.findById(new CustomerId(UUID.fromString("00000000-0000-7000-8000-00000000ffff"))))
                .isEmpty();
    }

    @Test
    void rejectsAnEmailThatAnotherCustomerUses() {
        FakeIdGenerator ids = new FakeIdGenerator();
        adapter.add(newCustomer(ids, "dana@example.com"));

        assertThatThrownBy(() -> adapter.add(newCustomer(ids, "Dana@Example.com")))
                .isInstanceOfSatisfying(DuplicateException.class,
                        e -> assertThat(e.code()).isEqualTo("customer.email_taken"));
    }

    @Test
    void leavesOtherConstraintViolationsUntranslated() {
        adapter.add(newCustomer(new FakeIdGenerator(), "dana@example.com"));
        entityManager.clear();

        // A second generator repeats the first ID, so the primary key rejects the row, not the email index.
        assertThatThrownBy(() -> adapter.add(newCustomer(new FakeIdGenerator(), "noa@example.com")))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    private Customer newCustomer(FakeIdGenerator ids, String email) {
        return Customer.create(ids, creationClock, "Dana Cohen", Email.of(email));
    }
}

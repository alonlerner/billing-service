package com.alonlerner.billing.billing.adapter.out.persistence;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.alonlerner.billing.MutableClock;
import com.alonlerner.billing.TestcontainersConfiguration;
import com.alonlerner.billing.billing.domain.BillingInterval;
import com.alonlerner.billing.billing.domain.Plan;
import com.alonlerner.billing.billing.domain.PlanId;
import com.alonlerner.billing.billing.domain.PlanStatus;
import com.alonlerner.billing.platform.persistence.JpaAuditingConfig;
import com.alonlerner.billing.shared.CursorPage;
import com.alonlerner.billing.shared.DuplicateException;
import com.alonlerner.billing.shared.FakeIdGenerator;
import com.alonlerner.billing.shared.Money;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.jpa.test.autoconfigure.TestEntityManager;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import({TestcontainersConfiguration.class, JpaAuditingConfig.class, PlanPersistenceAdapter.class})
class PlanPersistenceAdapterTest {

    private static final Instant CREATED = Instant.parse("2026-01-31T10:15:30Z");
    private static final Instant LATER = Instant.parse("2026-02-01T08:00:00Z");

    @TestConfiguration(proxyBeanMethods = false)
    static class AdjustableClock {

        @Bean
        MutableClock clock() {
            return new MutableClock(CREATED);
        }
    }

    private final FakeIdGenerator ids = new FakeIdGenerator();

    @Autowired
    private PlanPersistenceAdapter adapter;

    @Autowired
    private MutableClock clock;

    @Autowired
    private TestEntityManager entityManager;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @BeforeEach
    void resetTheClock() {
        clock.set(CREATED);
    }

    @Test
    void savesAndLoadsAPlan() {
        Plan plan = newPlan("Pro");

        adapter.add(plan);
        entityManager.clear();

        assertThat(adapter.findById(plan.id())).hasValueSatisfying(loaded -> {
            assertThat(loaded.id()).isEqualTo(plan.id());
            assertThat(loaded.name()).isEqualTo("Pro");
            assertThat(loaded.price()).isEqualTo(Money.of("12.00", "USD"));
            assertThat(loaded.interval()).isEqualTo(BillingInterval.MONTH);
            assertThat(loaded.status()).isEqualTo(PlanStatus.ACTIVE);
            assertThat(loaded.createdAt()).isEqualTo(CREATED);
        });
    }

    @Test
    void findsNothingForAnUnknownId() {
        assertThat(adapter.findById(new PlanId(UUID.fromString("00000000-0000-7000-8000-00000000ffff"))))
                .isEmpty();
    }

    @Test
    void archivingBumpsTheVersionAndUpdatedAt() {
        Plan plan = newPlan("Pro");
        adapter.add(plan);
        entityManager.clear();
        clock.set(LATER);

        archive(plan.id());
        entityManager.clear();

        Map<String, Object> row = jdbc.queryForMap(
                "SELECT status, created_at, updated_at, version FROM plans WHERE id = ?", plan.id().value());
        assertThat(row.get("status")).isEqualTo("ARCHIVED");
        assertThat(((Timestamp) row.get("created_at")).toInstant()).isEqualTo(CREATED);
        assertThat(((Timestamp) row.get("updated_at")).toInstant()).isEqualTo(LATER);
        assertThat(row.get("version")).isEqualTo(1L);
    }

    @Test
    void rejectsANameThatAnActivePlanUsesInAnyCasing() {
        adapter.add(newPlan("Pro"));

        assertThatThrownBy(() -> adapter.add(newPlan("PRO")))
                .isInstanceOfSatisfying(DuplicateException.class,
                        e -> assertThat(e.code()).isEqualTo("plan.name_taken"));
    }

    @Test
    void allowsTheNameOfAnArchivedPlan() {
        Plan old = newPlan("Pro");
        adapter.add(old);
        archive(old.id());
        Plan successor = newPlan("Pro");

        adapter.add(successor);
        entityManager.clear();

        assertThat(adapter.findById(successor.id())).hasValueSatisfying(
                loaded -> assertThat(loaded.isActive()).isTrue());
    }

    @Test
    void leavesOtherConstraintViolationsUntranslated() {
        adapter.add(newPlan("Pro"));
        entityManager.clear();

        // A second generator repeats the first ID, so the primary key rejects the row, not the name index.
        Plan sameId = Plan.create(new FakeIdGenerator(), clock, "Team", Money.of("40", "USD"), BillingInterval.MONTH);

        assertThatThrownBy(() -> adapter.add(sameId)).isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void rejectsAnUpdateThatOverlapsAnother() {
        TransactionTemplate first = new TransactionTemplate(transactionManager);
        TransactionTemplate second = new TransactionTemplate(transactionManager);
        second.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        Plan plan = newPlan("Pro");
        first.executeWithoutResult(status -> adapter.add(plan));

        // This test commits, so it removes its own rows instead of relying on the rollback.
        try {
            assertThatThrownBy(() -> first.executeWithoutResult(status -> {
                Plan stale = adapter.findById(plan.id()).orElseThrow();
                second.executeWithoutResult(inner -> archive(plan.id()));
                stale.archive();
                adapter.update(stale);
            })).isInstanceOf(OptimisticLockingFailureException.class);
        } finally {
            jdbc.execute("TRUNCATE TABLE plans CASCADE");
        }
    }

    @Test
    void listsPagesInIdOrder() {
        Plan one = newPlan("One");
        Plan two = newPlan("Two");
        Plan three = newPlan("Three");
        adapter.add(three);
        adapter.add(one);
        adapter.add(two);

        CursorPage<Plan> firstPage = adapter.list(null, null, 2);
        CursorPage<Plan> lastPage = adapter.list(null, two.id(), 2);

        assertThat(firstPage.items()).containsExactly(one, two);
        assertThat(firstPage.hasMore()).isTrue();
        assertThat(lastPage.items()).containsExactly(three);
        assertThat(lastPage.hasMore()).isFalse();
    }

    @Test
    void reportsNoMoreWhenThePageIsExactlyFull() {
        adapter.add(newPlan("One"));
        adapter.add(newPlan("Two"));

        CursorPage<Plan> page = adapter.list(null, null, 2);

        assertThat(page.items()).hasSize(2);
        assertThat(page.hasMore()).isFalse();
    }

    @Test
    void filtersTheListByStatus() {
        Plan one = newPlan("One");
        Plan two = newPlan("Two");
        Plan three = newPlan("Three");
        Plan four = newPlan("Four");
        adapter.add(one);
        adapter.add(two);
        adapter.add(three);
        adapter.add(four);
        archive(two.id());
        archive(four.id());

        CursorPage<Plan> active = adapter.list(PlanStatus.ACTIVE, null, 10);
        CursorPage<Plan> archived = adapter.list(PlanStatus.ARCHIVED, null, 1);

        assertThat(active.items()).containsExactly(one, three);
        assertThat(active.hasMore()).isFalse();
        assertThat(archived.items()).containsExactly(two);
        assertThat(archived.hasMore()).isTrue();
        assertThat(adapter.list(PlanStatus.ARCHIVED, two.id(), 1).items()).containsExactly(four);
    }

    private Plan newPlan(String name) {
        return Plan.create(ids, clock, name, Money.of("12", "USD"), BillingInterval.MONTH);
    }

    private void archive(PlanId id) {
        Plan plan = adapter.findById(id).orElseThrow();
        plan.archive();
        adapter.update(plan);
    }
}

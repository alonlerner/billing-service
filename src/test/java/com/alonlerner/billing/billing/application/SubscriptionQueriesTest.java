package com.alonlerner.billing.billing.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.alonlerner.billing.billing.domain.BillingInterval;
import com.alonlerner.billing.billing.domain.Plan;
import com.alonlerner.billing.billing.domain.Subscription;
import com.alonlerner.billing.billing.domain.SubscriptionId;
import com.alonlerner.billing.payments.PaymentMethodId;
import com.alonlerner.billing.shared.CustomerId;
import com.alonlerner.billing.shared.FakeIdGenerator;
import com.alonlerner.billing.shared.Money;
import com.alonlerner.billing.shared.NotFoundException;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import org.junit.jupiter.api.Test;

class SubscriptionQueriesTest {

    private final FakeIdGenerator ids = new FakeIdGenerator();
    private final Clock clock = Clock.fixed(Instant.EPOCH, ZoneOffset.UTC);
    private final InMemorySubscriptionRepository subscriptions = new InMemorySubscriptionRepository();
    private final SubscriptionQueries queries = new SubscriptionQueries(subscriptions);

    @Test
    void findsASubscription() {
        Subscription subscription = Subscription.create(ids, clock, new CustomerId(ids.newId()),
                Plan.create(ids, clock, "Pro", Money.of("12", "USD"), BillingInterval.MONTH),
                new PaymentMethodId(ids.newId()));
        subscriptions.add(subscription);

        assertThat(queries.get(subscription.id())).isEqualTo(subscription);
    }

    @Test
    void reportsAnUnknownSubscription() {
        assertThatThrownBy(() -> queries.get(new SubscriptionId(ids.newId())))
                .isInstanceOfSatisfying(NotFoundException.class,
                        e -> assertThat(e.code()).isEqualTo("subscription.not_found"));
    }
}

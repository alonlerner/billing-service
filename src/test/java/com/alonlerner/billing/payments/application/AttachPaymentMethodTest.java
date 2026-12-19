package com.alonlerner.billing.payments.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.alonlerner.billing.payments.PaymentMethodDetails;
import com.alonlerner.billing.payments.domain.CardBrand;
import com.alonlerner.billing.payments.port.AttachedCard;
import com.alonlerner.billing.payments.port.ChargeOutcome;
import com.alonlerner.billing.payments.port.PaymentProvider;
import com.alonlerner.billing.shared.CustomerId;
import com.alonlerner.billing.shared.DomainValidationException;
import com.alonlerner.billing.shared.DuplicateException;
import com.alonlerner.billing.shared.FakeIdGenerator;
import com.alonlerner.billing.shared.Money;
import java.time.Clock;
import java.time.Instant;
import java.time.YearMonth;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

class AttachPaymentMethodTest {

    private static final CustomerId CUSTOMER = new CustomerId(UUID.fromString("00000000-0000-7000-8000-0000000000aa"));
    private static final YearMonth EXPIRY = YearMonth.of(2029, 12);

    private final List<String> attachedTokens = new ArrayList<>();
    private AttachedCard answer = new AttachedCard("pm_1", CardBrand.VISA, "4242", EXPIRY);
    private final PaymentProvider provider = new PaymentProvider() {
        @Override
        public AttachedCard attach(String token) {
            attachedTokens.add(token);
            return answer;
        }

        @Override
        public ChargeOutcome charge(String cardReference, Money amount, String idempotencyKey) {
            throw new AssertionError("Adding a card must not charge it");
        }
    };
    private final InMemoryPaymentMethodRepository paymentMethods = new InMemoryPaymentMethodRepository();
    private final AttachPaymentMethod useCase = new AttachPaymentMethod(provider, paymentMethods,
            new FakeIdGenerator(), Clock.fixed(Instant.parse("2026-12-18T10:00:00Z"), ZoneOffset.UTC));

    @Test
    void savesWhatTheProviderReportsUnderItsReference() {
        PaymentMethodDetails details = useCase.addPaymentMethod(CUSTOMER, "tok_visa");

        assertThat(attachedTokens).containsExactly("tok_visa");
        assertThat(details.brand()).isEqualTo("VISA");
        assertThat(details.last4()).isEqualTo("4242");
        assertThat(details.expiry()).isEqualTo(EXPIRY);
        assertThat(paymentMethods.findById(details.id())).hasValueSatisfying(saved -> {
            assertThat(saved.customerId()).isEqualTo(CUSTOMER);
            assertThat(saved.token()).isEqualTo("pm_1");
        });
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {"", "  "})
    void rejectsAMissingTokenWithoutCallingTheProvider(String token) {
        assertThatThrownBy(() -> useCase.addPaymentMethod(CUSTOMER, token))
                .isInstanceOfSatisfying(DomainValidationException.class,
                        e -> assertThat(e.code()).isEqualTo("payment_method.token_required"));
        assertThat(attachedTokens).isEmpty();
    }

    @Test
    void refusesAnExpiredCardFromTheProvider() {
        answer = new AttachedCard("pm_1", CardBrand.VISA, "4242", YearMonth.of(2026, 11));

        assertThatThrownBy(() -> useCase.addPaymentMethod(CUSTOMER, "tok_visa"))
                .isInstanceOfSatisfying(DomainValidationException.class,
                        e -> assertThat(e.code()).isEqualTo("payment_method.expired"));
    }

    @Test
    void reportsAReferenceThatIsAlreadySaved() {
        useCase.addPaymentMethod(CUSTOMER, "tok_visa");

        assertThatThrownBy(() -> useCase.addPaymentMethod(CUSTOMER, "tok_visa"))
                .isInstanceOf(DuplicateException.class);
    }
}

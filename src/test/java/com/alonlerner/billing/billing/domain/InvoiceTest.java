package com.alonlerner.billing.billing.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.alonlerner.billing.MutableClock;
import com.alonlerner.billing.payments.PaymentMethodId;
import com.alonlerner.billing.shared.CustomerId;
import com.alonlerner.billing.shared.DomainException;
import com.alonlerner.billing.shared.DomainValidationException;
import com.alonlerner.billing.shared.FakeIdGenerator;
import com.alonlerner.billing.shared.InvalidStateTransitionException;
import com.alonlerner.billing.shared.Money;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class InvoiceTest {

    private static final Instant SIGNUP = Instant.parse("2027-01-31T10:15:30Z");

    private final FakeIdGenerator ids = new FakeIdGenerator();
    private final MutableClock clock = new MutableClock(SIGNUP);
    private final Plan plan = Plan.create(ids, clock, "Pro", Money.of("12.00", "USD"), BillingInterval.MONTH);
    private final Subscription subscription = Subscription.create(ids, clock,
            new CustomerId(UUID.fromString("00000000-0000-7000-8000-0000000000c1")), plan,
            new PaymentMethodId(UUID.fromString("00000000-0000-7000-8000-0000000000a1")));

    @Test
    void isCreatedOpenWithOneLineForThePlan() {
        Invoice invoice = invoiceFor(plan);

        assertThat(invoice.id()).isNotNull();
        assertThat(invoice.number()).isEqualTo(7);
        assertThat(invoice.customerId()).isEqualTo(subscription.customerId());
        assertThat(invoice.subscriptionId()).isEqualTo(subscription.id());
        assertThat(invoice.period()).isEqualTo(subscription.currentPeriod());
        assertThat(invoice.lines()).containsExactly(new InvoiceLine("Pro", Money.of("12.00", "USD")));
        assertThat(invoice.total()).isEqualTo(Money.of("12.00", "USD"));
        assertThat(invoice.status()).isEqualTo(InvoiceStatus.OPEN);
        assertThat(invoice.createdAt()).isEqualTo(SIGNUP);
        assertThat(invoice.paidAt()).isNull();
    }

    @Test
    void keepsTheOldNameAndPriceAfterThePlanChanges() {
        Invoice invoice = invoiceFor(plan);

        plan.changePrice(ids, clock, Money.of("20.00", "USD"));

        assertThat(invoice.lines()).containsExactly(new InvoiceLine("Pro", Money.of("12.00", "USD")));
    }

    @Test
    void anArchivedPlanIsStillBilledToItsSubscribers() {
        plan.archive();

        assertThat(invoiceFor(plan).total()).isEqualTo(Money.of("12.00", "USD"));
    }

    @Test
    void rejectsAPlanTheSubscriptionIsNotTo() {
        Plan other = Plan.create(ids, clock, "Team", Money.of("40.00", "USD"), BillingInterval.MONTH);

        assertRejected(() -> invoiceFor(other), DomainValidationException.class, "invoice.plan_mismatch");
    }

    @Test
    void aFreePlanGivesAZeroInvoice() {
        Plan free = Plan.create(ids, clock, "Free", Money.of("0", "USD"), BillingInterval.MONTH);
        Subscription toFree = Subscription.create(ids, clock, subscription.customerId(), free,
                subscription.paymentMethodId());

        Invoice invoice = Invoice.forPeriod(ids, clock, 7, toFree, free, toFree.currentPeriod());

        assertThat(invoice.total().isZero()).isTrue();
        assertThat(invoice.status()).isEqualTo(InvoiceStatus.OPEN);
    }

    @Test
    void totalIsTheSumOfTheLines() {
        Invoice invoice = invoiceWith(line("12.00"), line("0.10"), line("0.20"), line("-2.30"));

        assertThat(invoice.total()).isEqualTo(Money.of("10.00", "USD"));
    }

    @Test
    void rejectsNoLinesANegativeTotalAndMixedCurrencies() {
        assertRejected(this::invoiceWith, DomainValidationException.class, "invoice.lines_required");
        assertRejected(() -> invoiceWith(line("1.00"), line("-1.01")),
                DomainValidationException.class, "invoice.total_negative");
        assertRejected(() -> invoiceWith(line("1.00"), new InvoiceLine("Extra", Money.of("1.00", "EUR"))),
                DomainValidationException.class, "money.currency_mismatch");
    }

    @Test
    void linesCannotBeChanged() {
        List<InvoiceLine> source = new ArrayList<>(List.of(line("12.00")));
        Invoice invoice = Invoice.create(ids, clock, 7, subscription.id(), subscription.customerId(),
                subscription.currentPeriod(), source);

        source.add(line("1.00"));

        assertThat(invoice.lines()).containsExactly(line("12.00"));
        assertThatThrownBy(() -> invoice.lines().add(line("1.00"))).isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void recordsWhenItWasPaid() {
        Invoice invoice = invoiceFor(plan);
        Instant later = SIGNUP.plusSeconds(60);
        clock.set(later);

        invoice.markPaid(clock);

        assertThat(invoice.status()).isEqualTo(InvoiceStatus.PAID);
        assertThat(invoice.paidAt()).isEqualTo(later);
    }

    @Test
    void canBeVoided() {
        Invoice invoice = invoiceFor(plan);

        invoice.voidInvoice();

        assertThat(invoice.status()).isEqualTo(InvoiceStatus.VOID);
        assertThat(invoice.paidAt()).isNull();
    }

    @Test
    void aPaidInvoiceCannotBePaidAgainOrVoided() {
        Invoice invoice = invoiceFor(plan);
        invoice.markPaid(clock);
        clock.set(SIGNUP.plusSeconds(60));

        assertRejected(() -> invoice.markPaid(clock), InvalidStateTransitionException.class, "invoice.not_open");
        assertRejected(invoice::voidInvoice, InvalidStateTransitionException.class, "invoice.not_open");
        assertThat(invoice.status()).isEqualTo(InvoiceStatus.PAID);
        assertThat(invoice.paidAt()).isEqualTo(SIGNUP);
    }

    @Test
    void aVoidInvoiceCannotBePaidOrVoidedAgain() {
        Invoice invoice = invoiceFor(plan);
        invoice.voidInvoice();

        assertRejected(() -> invoice.markPaid(clock), InvalidStateTransitionException.class, "invoice.not_open");
        assertRejected(invoice::voidInvoice, InvalidStateTransitionException.class, "invoice.not_open");
        assertThat(invoice.status()).isEqualTo(InvoiceStatus.VOID);
    }

    @ParameterizedTest
    @CsvSource({"1, INV-000001", "123, INV-000123", "999999, INV-999999", "1234567, INV-1234567"})
    void showsItsNumberPaddedToAtLeastSixDigits(long number, String shown) {
        Invoice invoice = Invoice.forPeriod(ids, clock, number, subscription, plan, subscription.currentPeriod());

        assertThat(invoice.displayNumber()).isEqualTo(shown);
    }

    @Test
    void rejectsANumberBelowOne() {
        assertRejected(() -> Invoice.forPeriod(ids, clock, 0, subscription, plan, subscription.currentPeriod()),
                DomainValidationException.class, "invoice.number_invalid");
    }

    @Test
    void restoresAStoredInvoiceWhoseTotalMatchesItsLines() {
        Invoice original = invoiceFor(plan);

        Invoice restored = restore(original, Money.of("12.00", "USD"));

        assertThat(restored).isEqualTo(original);
        assertThat(restored.total()).isEqualTo(original.total());
    }

    @Test
    void refusesToRestoreATotalThatDoesNotMatchTheLines() {
        Invoice original = invoiceFor(plan);

        assertThatThrownBy(() -> restore(original, Money.of("11.99", "USD")))
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> restore(original, Money.of("12.00", "EUR")))
                .isInstanceOf(IllegalStateException.class);
    }

    private static Invoice restore(Invoice invoice, Money storedTotal) {
        return Invoice.restore(invoice.id(), invoice.number(), invoice.subscriptionId(), invoice.customerId(),
                invoice.period(), invoice.lines(), storedTotal, invoice.status(), invoice.paidAt(),
                invoice.createdAt());
    }

    private Invoice invoiceFor(Plan billed) {
        return Invoice.forPeriod(ids, clock, 7, subscription, billed, subscription.currentPeriod());
    }

    private Invoice invoiceWith(InvoiceLine... lines) {
        return Invoice.create(ids, clock, 7, subscription.id(), subscription.customerId(), subscription.currentPeriod(),
                List.of(lines));
    }

    private static InvoiceLine line(String amount) {
        return new InvoiceLine("Item", Money.of(amount, "USD"));
    }

    private static void assertRejected(Runnable action, Class<? extends DomainException> type, String code) {
        assertThatThrownBy(action::run)
                .isInstanceOfSatisfying(type, e -> assertThat(e.code()).isEqualTo(code));
    }
}

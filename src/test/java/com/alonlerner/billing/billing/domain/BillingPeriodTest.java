package com.alonlerner.billing.billing.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.alonlerner.billing.shared.DomainValidationException;
import java.time.Instant;
import java.util.List;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;

class BillingPeriodTest {

    @Test
    void firstPeriodStartsAtTheAnchorAndLastsOneInterval() {
        Instant anchor = Instant.parse("2027-03-15T23:59:59.123456Z");

        assertThat(BillingPeriod.of(anchor, BillingInterval.MONTH, 1))
                .isEqualTo(new BillingPeriod(anchor, Instant.parse("2027-04-15T23:59:59.123456Z")));
        assertThat(BillingPeriod.of(anchor, BillingInterval.YEAR, 1))
                .isEqualTo(new BillingPeriod(anchor, Instant.parse("2028-03-15T23:59:59.123456Z")));
    }

    @Test
    void monthlyFromJanuary31ReturnsToThe31stAfterShorterMonths() {
        Instant anchor = Instant.parse("2028-01-31T10:15:30Z");

        assertThat(starts(anchor, BillingInterval.MONTH, 13)).containsExactlyElementsOf(instantsAt("T10:15:30Z",
                "2028-01-31", "2028-02-29", "2028-03-31", "2028-04-30", "2028-05-31", "2028-06-30", "2028-07-31",
                "2028-08-31", "2028-09-30", "2028-10-31", "2028-11-30", "2028-12-31", "2029-01-31"));
    }

    @Test
    void monthlyFromJanuary31UsesFebruary28OutsideLeapYears() {
        Instant anchor = Instant.parse("2027-01-31T10:15:30Z");

        assertThat(starts(anchor, BillingInterval.MONTH, 3)).containsExactlyElementsOf(
                instantsAt("T10:15:30Z", "2027-01-31", "2027-02-28", "2027-03-31"));
    }

    @Test
    void yearlyFromFebruary29ReturnsToThe29thInTheNextLeapYear() {
        Instant anchor = Instant.parse("2028-02-29T00:00:00Z");

        assertThat(starts(anchor, BillingInterval.YEAR, 5)).containsExactlyElementsOf(
                instantsAt("T00:00:00Z", "2028-02-29", "2029-02-28", "2030-02-28", "2031-02-28", "2032-02-29"));
    }

    @Test
    void monthlyFromDecember31CrossesIntoTheNextYear() {
        Instant anchor = Instant.parse("2027-12-31T12:00:00Z");

        assertThat(BillingPeriod.of(anchor, BillingInterval.MONTH, 1))
                .isEqualTo(new BillingPeriod(anchor, Instant.parse("2028-01-31T12:00:00Z")));
    }

    @Test
    void eachPeriodEndsWhereTheNextOneStarts() {
        Instant anchor = Instant.parse("2028-01-31T10:15:30Z");

        for (BillingInterval interval : BillingInterval.values()) {
            for (int number = 1; number <= 48; number++) {
                assertThat(BillingPeriod.of(anchor, interval, number).end())
                        .isEqualTo(BillingPeriod.of(anchor, interval, number + 1).start());
            }
        }
    }

    @Test
    void rejectsAPeriodNumberBelowOne() {
        Instant anchor = Instant.parse("2027-01-01T00:00:00Z");

        assertRejected(() -> BillingPeriod.of(anchor, BillingInterval.MONTH, 0), "billing_period.number_invalid");
        assertRejected(() -> BillingPeriod.of(anchor, BillingInterval.MONTH, -1), "billing_period.number_invalid");
    }

    @Test
    void rejectsAMissingAnchorOrInterval() {
        assertRejected(() -> BillingPeriod.of(null, BillingInterval.MONTH, 1), "billing_period.anchor_required");
        assertRejected(() -> BillingPeriod.of(Instant.EPOCH, null, 1), "billing_period.interval_required");
    }

    @Test
    void rejectsMissingBoundsAndAnEndThatIsNotAfterTheStart() {
        assertRejected(() -> new BillingPeriod(null, Instant.EPOCH), "billing_period.bounds_required");
        assertRejected(() -> new BillingPeriod(Instant.EPOCH, null), "billing_period.bounds_required");
        assertRejected(() -> new BillingPeriod(Instant.EPOCH, Instant.EPOCH), "billing_period.end_not_after_start");
    }

    private static List<Instant> starts(Instant anchor, BillingInterval interval, int count) {
        return IntStream.rangeClosed(1, count)
                .mapToObj(number -> BillingPeriod.of(anchor, interval, number).start())
                .toList();
    }

    private static List<Instant> instantsAt(String time, String... dates) {
        return List.of(dates).stream().map(date -> Instant.parse(date + time)).toList();
    }

    private static void assertRejected(Runnable action, String code) {
        assertThatThrownBy(action::run)
                .isInstanceOfSatisfying(DomainValidationException.class, e -> assertThat(e.code()).isEqualTo(code));
    }
}

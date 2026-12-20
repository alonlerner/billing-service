package com.alonlerner.billing.billing.adapter.in.web;

import static org.assertj.core.api.Assertions.assertThat;

import com.alonlerner.billing.TestcontainersConfiguration;
import com.jayway.jsonpath.JsonPath;
import java.io.UnsupportedEncodingException;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;

/** The whole subscribe flow over HTTP, with the real database and the fake provider. */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class SubscriptionApiTest {

    private static final String UNKNOWN_ID = "00000000-0000-7000-8000-00000000ffff";

    @Autowired
    private MockMvcTester mvc;

    @Autowired
    private JdbcTemplate jdbc;

    private String customer;
    private String pro;

    @BeforeEach
    void createACustomerAndAPlan() {
        jdbc.execute("TRUNCATE TABLE customers, plans CASCADE");
        customer = created("/v1/customers", "{\"name\": \"Dana\", \"email\": \"dana@example.com\"}");
        pro = plan("Pro", "12.00");
    }

    @Test
    void subscribesAndCharges() {
        MvcTestResult result = subscribe(customer, pro, card("tok_visa"));

        assertThat(result).hasStatus(201);
        assertThat(result).bodyJson().extractingPath("$.status").isEqualTo("ACTIVE");
        assertThat(result).bodyJson().extractingPath("$.currentPeriod.start").isNotNull();
        assertThat(result).bodyJson().extractingPath("$.currentPeriod.end").isNotNull();
        assertThat(result.getResponse().getHeader("Location"))
                .isEqualTo("/v1/subscriptions/" + read(result, "$.id"));
        assertThat(statuses("subscriptions")).containsExactly("ACTIVE");
        assertThat(statuses("invoices")).containsExactly("PAID");
        assertThat(statuses("payment_attempts")).containsExactly("SUCCEEDED");
    }

    @ParameterizedTest
    @CsvSource({
            "tok_chargeDeclined,    card_declined,      false",
            "tok_insufficientFunds, insufficient_funds, true"})
    void reportsADeclineAndKeepsTheRecord(String token, String declineCode, boolean retryable) {
        MvcTestResult result = subscribe(customer, pro, card(token));

        assertThat(result).hasStatus(400);
        assertThat(result).bodyJson().extractingPath("$.code").isEqualTo("payment.declined");
        assertThat(result).bodyJson().extractingPath("$.declineCode").isEqualTo(declineCode);
        assertThat(result).bodyJson().extractingPath("$.retryable").isEqualTo(retryable);
        assertThat(result).bodyJson().extractingPath("$.subscriptionId").isEqualTo(
                jdbc.queryForObject("SELECT id::text FROM subscriptions", String.class));
        assertThat(statuses("subscriptions")).containsExactly("INCOMPLETE_EXPIRED");
        assertThat(statuses("invoices")).containsExactly("VOID");
        assertThat(statuses("payment_attempts")).containsExactly("FAILED");
    }

    @Test
    void acceptsASubscriptionWhoseChargeTimedOut() {
        String card = card("tok_chargeTimeout");

        MvcTestResult result = subscribe(customer, pro, card);

        assertThat(result).hasStatus(202);
        assertThat(result).bodyJson().extractingPath("$.status").isEqualTo("INCOMPLETE");
        assertThat(result.getResponse().getHeader("Location")).startsWith("/v1/subscriptions/");
        assertThat(statuses("invoices")).containsExactly("OPEN");
        assertThat(statuses("payment_attempts")).containsExactly("UNKNOWN");
        // A retry by the client must not charge again.
        assertProblem(subscribe(customer, pro, card), 409, "subscription.already_live");
        assertThat(statuses("payment_attempts")).hasSize(1);
    }

    @Test
    void subscribesToAFreePlanWithoutAPaymentAttempt() {
        MvcTestResult result = subscribe(customer, plan("Free", "0"), card("tok_chargeDeclined"));

        assertThat(result).hasStatus(201);
        assertThat(statuses("invoices")).containsExactly("PAID");
        assertThat(statuses("payment_attempts")).isEmpty();
    }

    @Test
    void readsASubscription() {
        String id = read(subscribe(customer, pro, card("tok_visa")), "$.id");

        MvcTestResult result = mvc.get().uri("/v1/subscriptions/{id}", id).exchange();

        assertThat(result).hasStatus(200);
        assertThat(result).bodyJson().extractingPath("$.id").isEqualTo(id);
        assertThat(result).bodyJson().extractingPath("$.customerId").isEqualTo(customer);
        assertThat(result).bodyJson().extractingPath("$.planId").isEqualTo(pro);
        assertThat(result).bodyJson().extractingPath("$.status").isEqualTo("ACTIVE");
    }

    @Test
    void reportsAnUnknownSubscription() {
        assertProblem(mvc.get().uri("/v1/subscriptions/{id}", UNKNOWN_ID).exchange(), 404,
                "subscription.not_found");
    }

    @Test
    void refusesASecondSubscriptionWithoutUsingAnInvoice() {
        String card = card("tok_visa");
        assertThat(subscribe(customer, pro, card)).hasStatus(201);

        assertProblem(subscribe(customer, plan("Team", "40.00"), card), 409, "subscription.already_live");
        assertThat(statuses("invoices")).hasSize(1);
        assertThat(statuses("payment_attempts")).hasSize(1);
    }

    @Test
    void refusesAnArchivedPlan() {
        String card = card("tok_visa");
        assertThat(mvc.post().uri("/v1/plans/{id}/archive", pro).exchange()).hasStatus(200);

        assertProblem(subscribe(customer, pro, card), 409, "subscription.plan_archived");
        assertThat(statuses("subscriptions")).isEmpty();
    }

    @Test
    void refusesAnUnknownCustomerPlanOrCard() {
        String card = card("tok_visa");

        assertProblem(subscribe(UNKNOWN_ID, pro, card), 404, "customer.not_found");
        assertProblem(subscribe(customer, UNKNOWN_ID, card), 404, "plan.not_found");
        assertProblem(subscribe(customer, pro, UNKNOWN_ID), 404, "payment_method.not_found");
        assertThat(statuses("subscriptions")).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = {"{\"customerId\": \"abc\"}", "{\"customerId\": 42}", "{"})
    void refusesAMalformedBody(String body) {
        assertProblem(post("/v1/subscriptions", body), 400, "request.malformed");
    }

    @Test
    void refusesAMissingId() {
        assertProblem(post("/v1/subscriptions", "{}"), 400, "customer.id_required");
    }

    @Test
    void cancelsNowAndAllowsANewSubscription() {
        String card = card("tok_visa");
        String id = read(subscribe(customer, pro, card), "$.id");

        MvcTestResult result = cancel(id, "NOW");

        assertThat(result).hasStatus(200);
        assertThat(result).bodyJson().extractingPath("$.status").isEqualTo("CANCELED");
        assertThat(result).bodyJson().extractingPath("$.canceledAt").isNotNull();
        assertThat(statuses("invoices")).containsExactly("PAID");
        assertProblem(cancel(id, "NOW"), 409, "subscription.not_active");
        assertThat(subscribe(customer, pro, card)).hasStatus(201);
    }

    @Test
    void schedulesACancellationAndUndoesIt() {
        String card = card("tok_visa");
        String id = read(subscribe(customer, pro, card), "$.id");

        MvcTestResult scheduled = cancel(id, "PERIOD_END");

        assertThat(scheduled).hasStatus(200);
        assertThat(scheduled).bodyJson().extractingPath("$.status").isEqualTo("ACTIVE");
        assertThat(scheduled).bodyJson().extractingPath("$.cancelAtPeriodEnd").isEqualTo(true);
        assertProblem(cancel(id, "PERIOD_END"), 409, "subscription.cancel_already_scheduled");
        // Still live until the period ends.
        assertProblem(subscribe(customer, pro, card), 409, "subscription.already_live");

        MvcTestResult undone = undoCancel(id);

        assertThat(undone).hasStatus(200);
        assertThat(undone).bodyJson().extractingPath("$.cancelAtPeriodEnd").isEqualTo(false);
        assertThat(jdbc.queryForObject("SELECT cancel_at_period_end FROM subscriptions", Boolean.class)).isFalse();
        assertProblem(undoCancel(id), 409, "subscription.cancel_not_scheduled");
    }

    @Test
    void refusesToCancelASubscriptionStillWaitingForItsCharge() {
        String id = read(subscribe(customer, pro, card("tok_chargeTimeout")), "$.id");

        assertProblem(cancel(id, "NOW"), 409, "subscription.not_active");
        assertThat(statuses("subscriptions")).containsExactly("INCOMPLETE");
        assertThat(statuses("invoices")).containsExactly("OPEN");
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "{}                    | subscription.cancel_when_required",
            "{\"when\": \"LATER\"} | subscription.cancel_when_invalid",
            "{\"when\": 1}         | request.malformed"})
    void refusesABadCancelRequest(String body, String code) {
        String id = read(subscribe(customer, pro, card("tok_visa")), "$.id");

        assertProblem(post("/v1/subscriptions/" + id + "/cancel", body), 400, code);
        assertThat(statuses("subscriptions")).containsExactly("ACTIVE");
    }

    @Test
    void cannotCancelAnUnknownSubscription() {
        assertProblem(cancel(UNKNOWN_ID, "NOW"), 404, "subscription.not_found");
        assertProblem(undoCancel(UNKNOWN_ID), 404, "subscription.not_found");
    }

    private MvcTestResult cancel(String subscriptionId, String when) {
        return post("/v1/subscriptions/" + subscriptionId + "/cancel", "{\"when\": \"%s\"}".formatted(when));
    }

    private MvcTestResult undoCancel(String subscriptionId) {
        return mvc.post().uri("/v1/subscriptions/{id}/undo-cancel", subscriptionId).exchange();
    }

    private MvcTestResult subscribe(String customerId, String planId, String cardId) {
        return post("/v1/subscriptions", "{\"customerId\": \"%s\", \"planId\": \"%s\", \"paymentMethodId\": \"%s\"}"
                .formatted(customerId, planId, cardId));
    }

    private String plan(String name, String price) {
        return created("/v1/plans", "{\"name\": \"%s\", \"price\": {\"amount\": \"%s\", \"currency\": \"USD\"},"
                .formatted(name, price) + " \"interval\": \"MONTH\"}");
    }

    private String card(String token) {
        return created("/v1/customers/" + customer + "/payment-methods", "{\"token\": \"%s\"}".formatted(token));
    }

    private String created(String uri, String body) {
        MvcTestResult result = post(uri, body);
        assertThat(result).hasStatus(201);
        return read(result, "$.id");
    }

    private MvcTestResult post(String uri, String body) {
        return mvc.post().uri(uri).contentType(MediaType.APPLICATION_JSON).content(body).exchange();
    }

    private List<String> statuses(String table) {
        return jdbc.queryForList("SELECT status FROM " + table, String.class);
    }

    private static String read(MvcTestResult result, String path) {
        try {
            return JsonPath.read(result.getResponse().getContentAsString(), path);
        } catch (UnsupportedEncodingException e) {
            throw new IllegalStateException(e);
        }
    }

    private static void assertProblem(MvcTestResult result, int status, String code) {
        assertThat(result).hasStatus(status);
        assertThat(result).bodyJson().extractingPath("$.code").isEqualTo(code);
    }
}

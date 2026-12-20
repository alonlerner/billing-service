package com.alonlerner.billing.billing.adapter.in.web;

import static org.assertj.core.api.Assertions.assertThat;

import com.alonlerner.billing.TestcontainersConfiguration;
import com.jayway.jsonpath.JsonPath;
import java.io.UnsupportedEncodingException;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;

/** A customer whose first signup was declined and whose second succeeded has two invoices. */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class InvoiceApiTest {

    private static final String UNKNOWN_ID = "00000000-0000-7000-8000-00000000ffff";

    @Autowired
    private MockMvcTester mvc;

    @Autowired
    private JdbcTemplate jdbc;

    private String customer;
    private String voided;
    private String paid;

    @BeforeEach
    void subscribeTwice() {
        jdbc.execute("TRUNCATE TABLE customers, plans CASCADE");
        customer = created("/v1/customers", "{\"name\": \"Dana\", \"email\": \"dana@example.com\"}");
        String plan = created("/v1/plans", "{\"name\": \"Pro\", \"price\": {\"amount\": \"12.00\","
                + " \"currency\": \"USD\"}, \"interval\": \"MONTH\"}");
        assertThat(subscribe(plan, card("tok_insufficientFunds"))).hasStatus(400);
        voided = jdbc.queryForObject("SELECT id::text FROM invoices", String.class);
        assertThat(subscribe(plan, card("tok_visa"))).hasStatus(201);
        paid = jdbc.queryForObject("SELECT id::text FROM invoices WHERE status = 'PAID'", String.class);
    }

    @Test
    void showsAPaidInvoiceWithItsLinesAndAttempt() {
        MvcTestResult result = get("/v1/invoices/" + paid);

        assertThat(result).hasStatus(200);
        assertThat(result).bodyJson().extractingPath("$.number").asString().matches("INV-\\d{6,}");
        assertThat(result).bodyJson().extractingPath("$.status").isEqualTo("PAID");
        assertThat(result).bodyJson().extractingPath("$.total.amount").isEqualTo("12.00");
        assertThat(result).bodyJson().extractingPath("$.total.currency").isEqualTo("USD");
        assertThat(result).bodyJson().extractingPath("$.paidAt").isNotNull();
        assertThat(result).bodyJson().extractingPath("$.lines[0].description").isEqualTo("Pro");
        assertThat(result).bodyJson().extractingPath("$.lines[0].amount.amount").isEqualTo("12.00");
        assertThat(result).bodyJson().extractingPath("$.attempts[0].status").isEqualTo("SUCCEEDED");
        assertThat(result).bodyText().doesNotContain("ch_fake", "pm_fake");
    }

    @Test
    void showsWhyADeclinedInvoiceWasVoided() {
        MvcTestResult result = get("/v1/invoices/" + voided);

        assertThat(result).bodyJson().extractingPath("$.status").isEqualTo("VOID");
        assertThat(result).bodyJson().extractingPath("$.attempts.length()").isEqualTo(1);
        assertThat(result).bodyJson().extractingPath("$.attempts[0].status").isEqualTo("FAILED");
        assertThat(result).bodyJson().extractingPath("$.attempts[0].declineCode").isEqualTo("insufficient_funds");
        assertThat(result).bodyJson().extractingPath("$.attempts[0].retryable").isEqualTo(true);
    }

    @Test
    void listsInvoicesNewestFirstInPages() {
        String history = "/v1/customers/" + customer + "/invoices";

        MvcTestResult first = get(history + "?limit=1");
        MvcTestResult second = get(history + "?limit=1&startingAfter=" + paid);

        assertThat(ids(get(history))).containsExactly(paid, voided);
        assertThat(ids(first)).containsExactly(paid);
        assertThat(first).bodyJson().extractingPath("$.hasMore").isEqualTo(true);
        assertThat(ids(second)).containsExactly(voided);
        assertThat(second).bodyJson().extractingPath("$.hasMore").isEqualTo(false);
    }

    @Test
    void reportsUnknownInvoicesAndCustomers() {
        assertProblem(get("/v1/invoices/" + UNKNOWN_ID), 404, "invoice.not_found");
        assertProblem(get("/v1/customers/" + UNKNOWN_ID + "/invoices"), 404, "customer.not_found");
    }

    @ParameterizedTest
    @ValueSource(strings = {"0", "101"})
    void rejectsABadLimit(String limit) {
        assertProblem(get("/v1/customers/" + customer + "/invoices?limit=" + limit), 400, "page.invalid_limit");
    }

    private MvcTestResult subscribe(String plan, String card) {
        return post("/v1/subscriptions", "{\"customerId\": \"%s\", \"planId\": \"%s\", \"paymentMethodId\": \"%s\"}"
                .formatted(customer, plan, card));
    }

    private String card(String token) {
        return created("/v1/customers/" + customer + "/payment-methods", "{\"token\": \"%s\"}".formatted(token));
    }

    private String created(String uri, String body) {
        MvcTestResult result = post(uri, body);
        assertThat(result).hasStatus(201);
        return JsonPath.read(body(result), "$.id");
    }

    private MvcTestResult post(String uri, String body) {
        return mvc.post().uri(uri).contentType(MediaType.APPLICATION_JSON).content(body).exchange();
    }

    private MvcTestResult get(String uri) {
        return mvc.get().uri(uri).exchange();
    }

    private static List<String> ids(MvcTestResult result) {
        return JsonPath.read(body(result), "$.data[*].id");
    }

    private static String body(MvcTestResult result) {
        try {
            return result.getResponse().getContentAsString();
        } catch (UnsupportedEncodingException e) {
            throw new IllegalStateException(e);
        }
    }

    private static void assertProblem(MvcTestResult result, int status, String code) {
        assertThat(result).hasStatus(status);
        assertThat(result).bodyJson().extractingPath("$.code").isEqualTo(code);
    }
}

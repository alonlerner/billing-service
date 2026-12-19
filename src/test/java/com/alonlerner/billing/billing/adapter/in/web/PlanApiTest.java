package com.alonlerner.billing.billing.adapter.in.web;

import static org.assertj.core.api.Assertions.assertThat;

import com.alonlerner.billing.TestcontainersConfiguration;
import com.jayway.jsonpath.JsonPath;
import java.io.UnsupportedEncodingException;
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

@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class PlanApiTest {

    @Autowired
    private MockMvcTester mvc;

    @Autowired
    private JdbcTemplate jdbc;

    @BeforeEach
    void emptyTheTable() {
        jdbc.execute("TRUNCATE TABLE plans CASCADE");
    }

    @Test
    void createsAPlanThatCanThenBeRead() throws UnsupportedEncodingException {
        MvcTestResult created = create(plan(" Pro ", "\"12\"", "\"USD\"", "\"MONTH\""));

        assertThat(created).hasStatus(201);
        String id = idOf(created);
        assertThat(created).hasHeader("Location", "/v1/plans/" + id);

        MvcTestResult read = mvc.get().uri("/v1/plans/{id}", id).exchange();

        assertThat(read).hasStatus(200);
        assertThat(read).bodyJson().extractingPath("$.id").isEqualTo(id);
        assertThat(read).bodyJson().extractingPath("$.name").isEqualTo("Pro");
        assertThat(read).bodyJson().extractingPath("$.price.amount").isEqualTo("12.00");
        assertThat(read).bodyJson().extractingPath("$.price.currency").isEqualTo("USD");
        assertThat(read).bodyJson().extractingPath("$.interval").isEqualTo("MONTH");
        assertThat(read).bodyJson().extractingPath("$.status").isEqualTo("ACTIVE");
        String createdAt = JsonPath.read(created.getResponse().getContentAsString(), "$.createdAt");
        assertThat(read).bodyJson().extractingPath("$.createdAt").isEqualTo(createdAt);
    }

    /** Each value is a raw JSON token, so a case can send a number or null where text is expected. */
    @ParameterizedTest
    @CsvSource(quoteCharacter = '\'', value = {
            "\"12.345\", \"USD\", \"MONTH\", money.too_many_decimals",
            "\"-1\",     \"USD\", \"MONTH\", plan.price_negative",
            "\"12\",     \"GBP\", \"MONTH\", money.unsupported_currency",
            "\"12\",     null,    \"MONTH\", money.currency_required",
            "\"12\",     \"USD\", \"WEEK\",  plan.interval_invalid",
            "\"12\",     \"USD\", null,      plan.interval_required",
            "12.50,      \"USD\", \"MONTH\", request.malformed",
            "12,         \"USD\", \"MONTH\", request.malformed",
            "\"12\",     true,    \"MONTH\", request.malformed",
            "\"12\",     \"USD\", 1,         request.malformed"})
    void rejectsBadInput(String amount, String currency, String interval, String code) {
        assertProblem(create(plan("Pro", amount, currency, interval)), 400, code);
    }

    @Test
    void requiresAPrice() {
        assertProblem(create("{\"name\": \"Pro\", \"interval\": \"MONTH\"}"), 400, "plan.price_required");
    }

    @Test
    void rejectsTheNameOfAnActivePlan() {
        createPlan("Pro");

        assertProblem(create(plan("PRO", "\"40\"", "\"USD\"", "\"YEAR\"")), 409, "plan.name_taken");
    }

    @Test
    void reportsAnUnknownPlan() {
        MvcTestResult result = mvc.get().uri("/v1/plans/00000000-0000-7000-8000-00000000ffff").exchange();

        assertProblem(result, 404, "plan.not_found");
    }

    @Test
    void listsPlansPageByPage() throws UnsupportedEncodingException {
        String first = createPlan("One");
        String second = createPlan("Two");
        String third = createPlan("Three");

        MvcTestResult page = list("?limit=2");

        assertThat(page).hasStatus(200);
        assertThat(page).bodyJson().extractingPath("$.data[*].id").asArray().containsExactly(first, second);
        assertThat(page).bodyJson().extractingPath("$.hasMore").isEqualTo(true);

        MvcTestResult next = list("?limit=2&startingAfter=" + second);

        assertThat(next).bodyJson().extractingPath("$.data[*].id").asArray().containsExactly(third);
        assertThat(next).bodyJson().extractingPath("$.hasMore").isEqualTo(false);
    }

    @Test
    void filtersTheListByStatus() throws UnsupportedEncodingException {
        String active = createPlan("One");
        String archived = createPlan("Two");
        assertThat(archive(archived)).hasStatus(200);

        assertThat(list("")).bodyJson().extractingPath("$.data[*].id").asArray()
                .containsExactly(active, archived);
        assertThat(list("?status=ACTIVE")).bodyJson().extractingPath("$.data[*].id").asArray()
                .containsExactly(active);
        assertThat(list("?status=ARCHIVED")).bodyJson().extractingPath("$.data[*].id").asArray()
                .containsExactly(archived);
    }

    @ParameterizedTest
    @ValueSource(strings = {"?limit=0", "?limit=101"})
    void rejectsALimitOutOfRange(String query) {
        assertProblem(list(query), 400, "page.invalid_limit");
    }

    @ParameterizedTest
    @ValueSource(strings = {"?limit=ten", "?status=active", "?status=DELETED", "?startingAfter=abc"})
    void rejectsAParameterOfTheWrongForm(String query) {
        assertProblem(list(query), 400, "request.invalid_parameter");
    }

    @Test
    void archivesAPlanOnce() {
        String id = createPlan("Pro");

        MvcTestResult archived = archive(id);

        assertThat(archived).hasStatus(200);
        assertThat(archived).bodyJson().extractingPath("$.status").isEqualTo("ARCHIVED");
        assertThat(get(id)).bodyJson().extractingPath("$.status").isEqualTo("ARCHIVED");
        assertProblem(archive(id), 409, "plan.already_archived");
    }

    /** Fails if the successor is inserted before the old plan is archived: the name would still be taken. */
    @Test
    void changesThePriceByReplacingThePlan() throws UnsupportedEncodingException {
        String oldId = createPlan("Pro");

        MvcTestResult changed = changePrice(oldId, "15", "EUR");

        assertThat(changed).hasStatus(201);
        String newId = idOf(changed);
        assertThat(newId).isNotEqualTo(oldId);
        assertThat(changed).hasHeader("Location", "/v1/plans/" + newId);
        assertThat(get(newId)).bodyJson().extractingPath("$.name").isEqualTo("Pro");
        assertThat(get(newId)).bodyJson().extractingPath("$.status").isEqualTo("ACTIVE");
        assertThat(get(newId)).bodyJson().extractingPath("$.price.amount").isEqualTo("15.00");
        assertThat(get(newId)).bodyJson().extractingPath("$.price.currency").isEqualTo("EUR");
        assertThat(get(oldId)).bodyJson().extractingPath("$.status").isEqualTo("ARCHIVED");
        assertThat(get(oldId)).bodyJson().extractingPath("$.price.amount").isEqualTo("12.00");
    }

    @Test
    void cannotChangeThePriceOfAnArchivedPlan() {
        String id = createPlan("Pro");
        archive(id);

        assertProblem(changePrice(id, "15", "USD"), 409, "plan.already_archived");
    }

    @Test
    void leavesThePlanAloneWhenThePriceChangeIsRejected() {
        String id = createPlan("Pro");

        assertProblem(changePrice(id, "12.00", "USD"), 400, "plan.price_unchanged");
        assertProblem(changePrice(id, "-1", "USD"), 400, "plan.price_negative");
        assertProblem(post("/v1/plans/" + id + "/change-price", "{}"), 400, "plan.price_required");

        assertThat(get(id)).bodyJson().extractingPath("$.status").isEqualTo("ACTIVE");
        assertThat(list("")).bodyJson().extractingPath("$.data[*].id").asArray().containsExactly(id);
    }

    @Test
    void cannotArchiveOrRepriceAnUnknownPlan() {
        String unknown = "00000000-0000-7000-8000-00000000ffff";

        assertProblem(archive(unknown), 404, "plan.not_found");
        assertProblem(changePrice(unknown, "15", "USD"), 404, "plan.not_found");
    }

    private MvcTestResult get(String id) {
        return mvc.get().uri("/v1/plans/{id}", id).exchange();
    }

    private MvcTestResult archive(String id) {
        return mvc.post().uri("/v1/plans/{id}/archive", id).exchange();
    }

    private MvcTestResult changePrice(String id, String amount, String currency) {
        String json = """
                {"price": {"amount": "%s", "currency": "%s"}}""".formatted(amount, currency);
        return post("/v1/plans/" + id + "/change-price", json);
    }

    private String createPlan(String name) {
        try {
            MvcTestResult created = create(plan(name, "\"12\"", "\"USD\"", "\"MONTH\""));
            assertThat(created).hasStatus(201);
            return idOf(created);
        } catch (UnsupportedEncodingException e) {
            throw new IllegalStateException(e);
        }
    }

    private static String idOf(MvcTestResult result) throws UnsupportedEncodingException {
        return JsonPath.read(result.getResponse().getContentAsString(), "$.id");
    }

    private static String plan(String name, String amount, String currency, String interval) {
        return """
                {"name": "%s", "price": {"amount": %s, "currency": %s}, "interval": %s}"""
                .formatted(name, amount, currency, interval);
    }

    private MvcTestResult create(String json) {
        return post("/v1/plans", json);
    }

    private MvcTestResult post(String uri, String json) {
        return mvc.post().uri(uri).contentType(MediaType.APPLICATION_JSON).content(json).exchange();
    }

    private MvcTestResult list(String query) {
        return mvc.get().uri("/v1/plans" + query).exchange();
    }

    private static void assertProblem(MvcTestResult result, int status, String code) {
        assertThat(result)
                .hasStatus(status)
                .hasContentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON)
                .bodyJson().extractingPath("$.code").isEqualTo(code);
    }
}

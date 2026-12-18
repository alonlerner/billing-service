package com.alonlerner.billing.billing.adapter.in.web;

import static org.assertj.core.api.Assertions.assertThat;

import com.alonlerner.billing.TestcontainersConfiguration;
import com.jayway.jsonpath.JsonPath;
import java.io.UnsupportedEncodingException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;

@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@ExtendWith(OutputCaptureExtension.class)
class CustomerApiTest {

    @Autowired
    private MockMvcTester mvc;

    @Autowired
    private JdbcTemplate jdbc;

    @BeforeEach
    void emptyTheTable() {
        // CASCADE also empties the tables that reference customers, such as payment_methods.
        jdbc.execute("TRUNCATE TABLE customers CASCADE");
    }

    @Test
    void createsACustomerThatCanThenBeRead() throws UnsupportedEncodingException {
        MvcTestResult created = create("{\"name\": \" Dana Cohen \", \"email\": \"Dana@Example.com\"}");

        assertThat(created).hasStatus(201);
        String body = created.getResponse().getContentAsString();
        String id = JsonPath.read(body, "$.id");
        assertThat(created).hasHeader("Location", "/v1/customers/" + id);
        assertThat(created).bodyJson().extractingPath("$.name").isEqualTo("Dana Cohen");
        assertThat(created).bodyJson().extractingPath("$.email").isEqualTo("dana@example.com");

        MvcTestResult read = mvc.get().uri("/v1/customers/{id}", id).exchange();

        assertThat(read).hasStatus(200);
        assertThat(read).bodyJson().extractingPath("$.id").isEqualTo(id);
        assertThat(read).bodyJson().extractingPath("$.name").isEqualTo("Dana Cohen");
        assertThat(read).bodyJson().extractingPath("$.email").isEqualTo("dana@example.com");
        assertThat(read).bodyJson().extractingPath("$.createdAt").asString().endsWith("Z");
    }

    @Test
    void rejectsAnInvalidEmail() {
        assertProblem(create("{\"name\": \"Dana\", \"email\": \"not-an-email\"}"), 400, "email.invalid");
    }

    @Test
    void rejectsAMissingName() {
        assertProblem(create("{\"email\": \"dana@example.com\"}"), 400, "customer.name_required");
    }

    @Test
    void rejectsATakenEmail() {
        assertThat(create("{\"name\": \"Dana\", \"email\": \"dana@example.com\"}")).hasStatus(201);

        assertProblem(create("{\"name\": \"Noa\", \"email\": \"DANA@example.com\"}"), 409, "customer.email_taken");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM customers", Long.class)).isEqualTo(1);
    }

    @Test
    void rejectsANumberWhereTextIsExpected() {
        assertProblem(create("{\"name\": 123, \"email\": \"dana@example.com\"}"), 400, "request.malformed");
    }

    /** The database's error message quotes the duplicate value, so Hibernate must not log it. */
    @Test
    void keepsATakenEmailOutOfTheLogs(CapturedOutput output) {
        String json = "{\"name\": \"Dana\", \"email\": \"private.person@example.com\"}";
        assertThat(create(json)).hasStatus(201);

        assertThat(create(json)).hasStatus(409);

        assertThat(output).doesNotContain("private.person");
    }

    @Test
    void rejectsUnreadableJson() {
        assertProblem(create("{\"name\": "), 400, "request.malformed");
    }

    @Test
    void reportsAnUnknownCustomer() {
        MvcTestResult result = mvc.get().uri("/v1/customers/00000000-0000-7000-8000-00000000ffff").exchange();

        assertProblem(result, 404, "customer.not_found");
    }

    private MvcTestResult create(String json) {
        return mvc.post().uri("/v1/customers").contentType(MediaType.APPLICATION_JSON).content(json).exchange();
    }

    private static void assertProblem(MvcTestResult result, int status, String code) {
        assertThat(result)
                .hasStatus(status)
                .hasContentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON)
                .bodyJson().extractingPath("$.code").isEqualTo(code);
    }
}

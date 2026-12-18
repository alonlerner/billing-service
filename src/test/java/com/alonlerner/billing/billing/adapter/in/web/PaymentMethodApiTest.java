package com.alonlerner.billing.billing.adapter.in.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;

import com.alonlerner.billing.TestcontainersConfiguration;
import com.alonlerner.billing.payments.port.PaymentProvider;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;
import org.springframework.transaction.support.TransactionSynchronizationManager;

@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class PaymentMethodApiTest {

    private static final UUID CUSTOMER = UUID.fromString("00000000-0000-7000-8000-0000000000aa");

    @Autowired
    private MockMvcTester mvc;

    @Autowired
    private JdbcTemplate jdbc;

    /** A spy, to see what surrounds the real fake provider's call. */
    @MockitoSpyBean
    private PaymentProvider provider;

    @BeforeEach
    void insertOneCustomer() {
        jdbc.execute("TRUNCATE TABLE customers CASCADE");
        jdbc.update("INSERT INTO customers (id, name, email) VALUES (?, 'Dana', 'dana@example.com')", CUSTOMER);
    }

    @Test
    void addsACard() {
        MvcTestResult result = add(CUSTOMER, "{\"token\": \"tok_visa\"}");

        assertThat(result).hasStatus(201);
        assertThat(result).bodyJson().extractingPath("$.brand").isEqualTo("VISA");
        assertThat(result).bodyJson().extractingPath("$.last4").isEqualTo("4242");
        assertThat(result).bodyJson().extractingPath("$.expiryMonth").isNotNull();
        assertThat(result).bodyJson().extractingPath("$.expiryYear").isNotNull();
        assertThat(result).bodyText().doesNotContain("pm_fake");
        assertThat(savedCards()).isOne();
    }

    @Test
    void callsTheProviderOutsideAnyTransaction() {
        boolean[] inTransaction = {true};
        doAnswer(invocation -> {
            inTransaction[0] = TransactionSynchronizationManager.isActualTransactionActive();
            return invocation.callRealMethod();
        }).when(provider).attach(anyString());

        assertThat(add(CUSTOMER, "{\"token\": \"tok_visa\"}")).hasStatus(201);
        assertThat(inTransaction[0]).isFalse();
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "{\"token\": \"tok_cardDeclined\"} | payment_method.declined",
            "{\"token\": \"tok_nope\"}         | payment_method.token_unknown",
            "{}                                | payment_method.token_required",
            "{\"token\": 4242}                 | request.malformed"})
    void rejectsBadRequestsAndSavesNothing(String body, String code) {
        MvcTestResult result = add(CUSTOMER, body);

        assertThat(result).hasStatus(400);
        assertThat(result).bodyJson().extractingPath("$.code").isEqualTo(code);
        assertThat(savedCards()).isZero();
    }

    @Test
    void reportsAnUnknownCustomer() {
        MvcTestResult result = add(UUID.fromString("00000000-0000-7000-8000-0000000000cc"),
                "{\"token\": \"tok_visa\"}");

        assertThat(result).hasStatus(404);
        assertThat(result).bodyJson().extractingPath("$.code").isEqualTo("customer.not_found");
        assertThat(savedCards()).isZero();
    }

    private MvcTestResult add(UUID customerId, String body) {
        return mvc.post().uri("/v1/customers/{id}/payment-methods", customerId)
                .contentType(MediaType.APPLICATION_JSON)
                .content(body)
                .exchange();
    }

    private int savedCards() {
        return jdbc.queryForObject("SELECT count(*) FROM payment_methods", Integer.class);
    }
}

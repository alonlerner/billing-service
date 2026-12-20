package com.alonlerner.billing.platform.web;

import static org.assertj.core.api.Assertions.assertThat;

import com.alonlerner.billing.shared.DomainValidationException;
import com.alonlerner.billing.shared.DuplicateException;
import com.alonlerner.billing.shared.InvalidStateTransitionException;
import com.alonlerner.billing.shared.NotFoundException;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@WebMvcTest(controllers = ApiExceptionHandlerTest.ThrowingController.class)
@Import(ApiExceptionHandlerTest.ThrowingController.class)
class ApiExceptionHandlerTest {

    @Autowired
    private MockMvcTester mvc;

    @ParameterizedTest
    @CsvSource({
            "/test/invalid,      400, test.invalid",
            "/test/not-found,    404, test.not_found",
            "/test/state,        409, test.invalid_transition",
            "/test/duplicate,    409, test.duplicate",
            "/test/stale,        409, request.concurrent_modification",
            "/test/unexpected,   500, internal_error",
            "/test/items/abc,    400, request.invalid_parameter",
            "/test/nothing-here, 404, request.not_found"})
    void answersWithProblemDetailsAndACode(String path, int status, String code) {
        assertProblem(mvc.get().uri(path).exchange(), status, code);
    }

    @Test
    void usesTheDomainMessageAsDetail() {
        assertThat(mvc.get().uri("/test/invalid"))
                .bodyJson().extractingPath("$.detail").isEqualTo("Value is not valid");
    }

    @Test
    void addsTheDetailsOfADomainErrorWithoutLettingThemReplaceTheCode() {
        MvcTestResult result = mvc.get().uri("/test/detailed").exchange();

        assertProblem(result, 400, "test.detailed");
        assertThat(result).bodyJson().extractingPath("$.reason").isEqualTo("too_small");
        assertThat(result).bodyJson().extractingPath("$.retryable").isEqualTo(false);
    }

    @Test
    void hidesTheCauseOfAnUnexpectedError() {
        assertThat(mvc.get().uri("/test/unexpected"))
                .bodyText().doesNotContain("secret");
    }

    @Test
    void rejectsUnreadableJson() {
        MvcTestResult result = mvc.post().uri("/test/body")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\": ")
                .exchange();

        assertProblem(result, 400, "request.malformed");
    }

    @Test
    void rejectsAnUnsupportedMethod() {
        assertProblem(mvc.delete().uri("/test/invalid").exchange(), 405, "request.method_not_allowed");
    }

    private static void assertProblem(MvcTestResult result, int status, String code) {
        assertThat(result)
                .hasStatus(status)
                .hasContentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON)
                .bodyJson().extractingPath("$.code").isEqualTo(code);
    }

    @RestController
    @RequestMapping("/test")
    static class ThrowingController {

        @GetMapping("/invalid")
        void invalid() {
            throw new DomainValidationException("test.invalid", "Value is not valid");
        }

        @GetMapping("/detailed")
        void detailed() {
            throw new DomainValidationException("test.detailed", "Value is too small",
                    Map.of("reason", "too_small", "retryable", false, "code", "test.impostor"));
        }

        @GetMapping("/not-found")
        void notFound() {
            throw new NotFoundException("test.not_found", "Thing not found");
        }

        @GetMapping("/state")
        void state() {
            throw new InvalidStateTransitionException("test.invalid_transition", "Thing is already done");
        }

        @GetMapping("/duplicate")
        void duplicate() {
            throw new DuplicateException("test.duplicate", "Thing already exists");
        }

        @GetMapping("/stale")
        void stale() {
            throw new OptimisticLockingFailureException("Row was updated by another transaction");
        }

        @GetMapping("/unexpected")
        void unexpected() {
            throw new IllegalStateException("secret internal detail");
        }

        @GetMapping("/items/{id}")
        void item(@PathVariable UUID id) {
        }

        @PostMapping("/body")
        void body(@RequestBody Payload payload) {
        }

        record Payload(String name) {
        }
    }
}

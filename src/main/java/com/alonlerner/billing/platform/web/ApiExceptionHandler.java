package com.alonlerner.billing.platform.web;

import com.alonlerner.billing.shared.DomainException;
import com.alonlerner.billing.shared.DomainValidationException;
import com.alonlerner.billing.shared.DuplicateException;
import com.alonlerner.billing.shared.InvalidStateTransitionException;
import com.alonlerner.billing.shared.NotFoundException;
import org.jspecify.annotations.Nullable;
import org.springframework.beans.TypeMismatchException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;

/**
 * Turns every error into RFC 9457 Problem Details with a stable {@code code} field. Bad input is 400, conflicts
 * are 409, and anything unexpected is a 500 that is logged and hides its cause from the client.
 */
@RestControllerAdvice
public class ApiExceptionHandler extends ResponseEntityExceptionHandler {

    private static final String CODE = "code";

    @ExceptionHandler(DomainValidationException.class)
    public @Nullable ResponseEntity<Object> handleValidation(DomainValidationException ex, WebRequest request) {
        return domainProblem(ex, HttpStatus.BAD_REQUEST, request);
    }

    @ExceptionHandler(NotFoundException.class)
    public @Nullable ResponseEntity<Object> handleNotFound(NotFoundException ex, WebRequest request) {
        return domainProblem(ex, HttpStatus.NOT_FOUND, request);
    }

    @ExceptionHandler({InvalidStateTransitionException.class, DuplicateException.class})
    public @Nullable ResponseEntity<Object> handleConflict(DomainException ex, WebRequest request) {
        return domainProblem(ex, HttpStatus.CONFLICT, request);
    }

    @ExceptionHandler(OptimisticLockingFailureException.class)
    public @Nullable ResponseEntity<Object> handleStaleVersion(OptimisticLockingFailureException ex,
            WebRequest request) {
        return problem(ex, HttpStatus.CONFLICT, "request.concurrent_modification",
                "The resource was changed by another request. Reload it and try again.", request);
    }

    @ExceptionHandler(Exception.class)
    public @Nullable ResponseEntity<Object> handleUnexpected(Exception ex, WebRequest request) {
        return problem(ex, HttpStatus.INTERNAL_SERVER_ERROR, "internal_error", "An unexpected error occurred.",
                request);
    }

    /** Every handler ends here, including Spring's own for framework errors such as unreadable JSON. */
    @Override
    protected @Nullable ResponseEntity<Object> handleExceptionInternal(Exception ex, @Nullable Object body,
            HttpHeaders headers, HttpStatusCode statusCode, WebRequest request) {
        if (statusCode.is5xxServerError()) {
            logger.error("Request failed: " + request.getDescription(false), ex);
        }
        ResponseEntity<Object> response = super.handleExceptionInternal(ex, body, headers, statusCode, request);
        if (response != null && response.getBody() instanceof ProblemDetail problem && !hasCode(problem)) {
            problem.setProperty(CODE, frameworkCode(ex, statusCode));
        }
        return response;
    }

    private @Nullable ResponseEntity<Object> domainProblem(DomainException ex, HttpStatus status,
            WebRequest request) {
        ProblemDetail body = ProblemDetail.forStatusAndDetail(status, ex.getMessage());
        ex.details().forEach(body::setProperty);
        return problem(ex, body, status, ex.code(), request);
    }

    private @Nullable ResponseEntity<Object> problem(Exception ex, HttpStatus status, String code, String detail,
            WebRequest request) {
        return problem(ex, ProblemDetail.forStatusAndDetail(status, detail), status, code, request);
    }

    private @Nullable ResponseEntity<Object> problem(Exception ex, ProblemDetail body, HttpStatus status, String code,
            WebRequest request) {
        // Set last, so no detail can replace the code.
        body.setProperty(CODE, code);
        return handleExceptionInternal(ex, body, new HttpHeaders(), status, request);
    }

    private static boolean hasCode(ProblemDetail problem) {
        return problem.getProperties() != null && problem.getProperties().containsKey(CODE);
    }

    private static String frameworkCode(Exception ex, HttpStatusCode status) {
        if (ex instanceof HttpMessageNotReadableException) {
            return "request.malformed";
        }
        if (ex instanceof TypeMismatchException) {
            return "request.invalid_parameter";
        }
        return switch (status.value()) {
            case 404 -> "request.not_found";
            case 405 -> "request.method_not_allowed";
            case 406 -> "request.not_acceptable";
            case 415 -> "request.unsupported_media_type";
            default -> status.is4xxClientError() ? "request.invalid" : "internal_error";
        };
    }
}

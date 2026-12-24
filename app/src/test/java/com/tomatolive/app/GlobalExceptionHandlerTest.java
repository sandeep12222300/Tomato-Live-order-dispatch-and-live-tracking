package com.tomatolive.app;

import com.tomatolive.app.presentation.GlobalExceptionHandler;
import com.tomatolive.common.domain.exception.AccessDeniedException;
import com.tomatolive.common.domain.exception.DomainRuleViolationException;
import com.tomatolive.common.domain.exception.ResourceNotFoundException;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;

import static org.assertj.core.api.Assertions.assertThat;

class GlobalExceptionHandlerTest {

    private final GlobalExceptionHandler handler = new GlobalExceptionHandler();

    @Test
    void handlesResourceNotFound() {
        ProblemDetail problem = handler.handleNotFound(new ResourceNotFoundException("Order", "123"));
        assertThat(problem.getStatus()).isEqualTo(HttpStatus.NOT_FOUND.value());
        assertThat(problem.getProperties()).containsEntry("resourceType", "Order");
    }

    @Test
    void handlesDomainRuleViolation() {
        ProblemDetail problem = handler.handleDomainViolation(new DomainRuleViolationException("Rule broken"));
        assertThat(problem.getStatus()).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY.value());
        assertThat(problem.getDetail()).isEqualTo("Rule broken");
    }

    @Test
    void handlesDomainAccessDenied() {
        ProblemDetail problem = handler.handleAccessDenied(new AccessDeniedException("Not owner"));
        assertThat(problem.getStatus()).isEqualTo(HttpStatus.FORBIDDEN.value());
    }

    @Test
    void handlesSpringSecurityAccessDenied() {
        ProblemDetail problem = handler.handleSpringAccessDenied(
                new org.springframework.security.access.AccessDeniedException("Forbidden"));
        assertThat(problem.getStatus()).isEqualTo(HttpStatus.FORBIDDEN.value());
        assertThat(problem.getDetail()).isEqualTo("Access denied");
    }

    @Test
    void handlesIllegalArgument() {
        ProblemDetail problem = handler.handleIllegalArgument(new IllegalArgumentException("Bad input"));
        assertThat(problem.getStatus()).isEqualTo(HttpStatus.BAD_REQUEST.value());
    }

    @Test
    void handlesUnexpectedExceptionWithoutLeakingDetails() {
        ProblemDetail problem = handler.handleUnexpected(new RuntimeException("secret db error"));
        assertThat(problem.getStatus()).isEqualTo(HttpStatus.INTERNAL_SERVER_ERROR.value());
        assertThat(problem.getDetail()).isEqualTo("An unexpected error occurred");
    }
}

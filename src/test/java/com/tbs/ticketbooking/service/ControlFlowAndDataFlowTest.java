package com.tbs.ticketbooking.service;

import com.tbs.ticketbooking.exception.BookingException;
import com.tbs.ticketbooking.exception.GlobalExceptionHandler;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.BadCredentialsException;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Control-Flow (Basis-Path) and Exception-Path Tests for GlobalExceptionHandler.
 *
 * Exercises every exception-handler branch (previously uncovered by service-only PITest runs):
 *   - Path 1: BookingException (custom status)
 *   - Path 2: ObjectOptimisticLockingFailureException -> 409 CONFLICT
 *   - Path 3: BadCredentialsException -> 401 UNAUTHORIZED
 *   - Path 4: AccessDeniedException -> 403 FORBIDDEN
 *   - Path 5: Generic RuntimeException -> 500 INTERNAL_SERVER_ERROR
 */
@DisplayName("Control-Flow & Exception-Path Tests — GlobalExceptionHandler")
class ControlFlowAndDataFlowTest {

    private final GlobalExceptionHandler handler = new GlobalExceptionHandler();

    @Test
    @DisplayName("CFG Path 1: BookingException maps to ProblemDetail with exact status & timestamp")
    void handleBookingException_MapsStatus() {
        BookingException ex = BookingException.notFound("Booking", UUID.randomUUID());
        ProblemDetail pd = handler.handleBookingException(ex);

        assertThat(pd.getStatus()).isEqualTo(HttpStatus.NOT_FOUND.value());
        assertThat(pd.getTitle()).isEqualTo("Booking Error");
        assertThat(pd.getProperties()).containsKey("timestamp");
    }

    @Test
    @DisplayName("CFG Path 2: ObjectOptimisticLockingFailureException -> 409 Conflict")
    void handleOptimisticLock_Returns409() {
        var ex = new ObjectOptimisticLockingFailureException("Seat", UUID.randomUUID());
        ProblemDetail pd = handler.handleOptimisticLock(ex);

        assertThat(pd.getStatus()).isEqualTo(HttpStatus.CONFLICT.value());
        assertThat(pd.getTitle()).isEqualTo("Concurrency Conflict");
        assertThat(pd.getDetail()).contains("Concurrent modification");
    }

    @Test
    @DisplayName("CFG Path 3: BadCredentialsException -> 401 Unauthorized")
    void handleBadCredentials_Returns401() {
        ProblemDetail pd = handler.handleBadCredentials(new BadCredentialsException("bad"));

        assertThat(pd.getStatus()).isEqualTo(HttpStatus.UNAUTHORIZED.value());
        assertThat(pd.getTitle()).isEqualTo("Authentication Failed");
    }

    @Test
    @DisplayName("CFG Path 4: AccessDeniedException -> 403 Forbidden")
    void handleAccessDenied_Returns403() {
        ProblemDetail pd = handler.handleAccessDenied(new AccessDeniedException("denied"));

        assertThat(pd.getStatus()).isEqualTo(HttpStatus.FORBIDDEN.value());
        assertThat(pd.getTitle()).isEqualTo("Access Denied");
    }

    @Test
    @DisplayName("CFG Path 5: Unhandled generic Exception -> 500 Internal Server Error")
    void handleGenericException_Returns500() {
        ProblemDetail pd = handler.handleGeneric(new RuntimeException("unexpected boom"));

        assertThat(pd.getStatus()).isEqualTo(HttpStatus.INTERNAL_SERVER_ERROR.value());
        assertThat(pd.getTitle()).isEqualTo("Internal Server Error");
        assertThat(pd.getProperties()).containsKey("timestamp");
    }
}

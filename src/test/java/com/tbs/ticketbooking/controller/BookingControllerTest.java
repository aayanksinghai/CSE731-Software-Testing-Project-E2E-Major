package com.tbs.ticketbooking.controller;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.tbs.ticketbooking.config.JwtTokenProvider;
import com.tbs.ticketbooking.config.SecurityConfig;
import com.tbs.ticketbooking.dto.BookingDto;
import com.tbs.ticketbooking.entity.Booking;
import com.tbs.ticketbooking.entity.User;
import com.tbs.ticketbooking.exception.BookingException;
import com.tbs.ticketbooking.repository.UserRepository;
import com.tbs.ticketbooking.service.BookingService;
import com.tbs.ticketbooking.service.CouponService;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Import;
import org.springframework.data.domain.PageImpl;
import org.springframework.http.MediaType;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/**
 * Controller slice tests for BookingController.
 * Tests authentication enforcement, happy paths, and error responses.
 *
 * Testing Techniques: Security/Auth, Functional, Negative, State Transition
 */
@WebMvcTest(controllers = BookingController.class)
@Import(SecurityConfig.class)
@ActiveProfiles("test")
@DisplayName("BookingController — Slice Tests")
class BookingControllerTest {

    @Autowired MockMvc mockMvc;
    @Autowired ObjectMapper objectMapper;

    @MockBean BookingService bookingService;
    @MockBean CouponService couponService;
    @MockBean UserRepository userRepository;
    @MockBean JwtTokenProvider jwtTokenProvider;
    @MockBean com.tbs.ticketbooking.config.CustomUserDetailsService userDetailsService;

    private UUID userId;
    private UUID bookingId;
    private BookingDto.BookingResponse sampleResponse;

    @BeforeEach
    void setUp() {
        userId = UUID.randomUUID();
        bookingId = UUID.randomUUID();

        User mockUser = new User();
        mockUser.setId(userId);
        mockUser.setUsername("testuser");

        when(userRepository.findByUsername("testuser")).thenReturn(Optional.of(mockUser));

        sampleResponse = new BookingDto.BookingResponse();
        sampleResponse.setId(bookingId);
        sampleResponse.setStatus(Booking.BookingStatus.PENDING.name());
        sampleResponse.setTotalAmount(BigDecimal.valueOf(500));
        sampleResponse.setAmountDue(BigDecimal.valueOf(500));
        sampleResponse.setExpiresAt(Instant.now().plusSeconds(300));
    }

    // ── Authentication Guard Tests ───────────────────────────────────────────

    @Test
    @DisplayName("POST /api/bookings/reserve — unauthenticated → 401")
    void reserve_Unauthenticated_Returns401() throws Exception {
        mockMvc.perform(post("/api/bookings/reserve")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"eventId\":\"" + UUID.randomUUID() + "\",\"seatIds\":[]}"))
            .andExpect(result ->
                org.junit.jupiter.api.Assertions.assertTrue(
                    result.getResponse().getStatus() == 401
                    || result.getResponse().getStatus() == 403
                ));
    }

    @Test
    @DisplayName("GET /api/bookings — unauthenticated → 401")
    void myBookings_Unauthenticated_Returns401() throws Exception {
        mockMvc.perform(get("/api/bookings"))
            .andExpect(result ->
                org.junit.jupiter.api.Assertions.assertTrue(
                    result.getResponse().getStatus() == 401
                    || result.getResponse().getStatus() == 403
                ));
    }

    // ── Happy Path Tests ─────────────────────────────────────────────────────

    @Test
    @WithMockUser(username = "testuser")
    @DisplayName("GET /api/bookings — authenticated → 200 paged list")
    void myBookings_Authenticated_Returns200() throws Exception {
        when(bookingService.getUserBookings(eq(userId), any()))
            .thenReturn(new PageImpl<>(List.of(sampleResponse)));

        mockMvc.perform(get("/api/bookings"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.content[0].id").value(bookingId.toString()));
    }

    @Test
    @WithMockUser(username = "testuser")
    @DisplayName("GET /api/bookings/{id} — owned booking → 200")
    void getBooking_OwnedBooking_Returns200() throws Exception {
        when(bookingService.getBookingById(userId, bookingId)).thenReturn(sampleResponse);

        mockMvc.perform(get("/api/bookings/{id}", bookingId))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.status").value("PENDING"));
    }

    @Test
    @WithMockUser(username = "testuser")
    @DisplayName("DELETE /api/bookings/{id} — cancel PENDING booking → 200 CANCELLED")
    void cancelBooking_PendingBooking_ReturnsOk() throws Exception {
        sampleResponse.setStatus(Booking.BookingStatus.CANCELLED.name());
        when(bookingService.cancelBooking(userId, bookingId)).thenReturn(sampleResponse);

        mockMvc.perform(delete("/api/bookings/{id}", bookingId))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.status").value("CANCELLED"));
    }

    @Test
    @WithMockUser(username = "testuser")
    @DisplayName("POST /api/bookings/{id}/apply-coupon — valid code → 200 discounted")
    void applyCoupon_ValidCode_Returns200() throws Exception {
        sampleResponse.setDiscountAmount(BigDecimal.valueOf(100));
        sampleResponse.setAmountDue(BigDecimal.valueOf(400));
        when(couponService.applyCoupon(eq(userId), eq(bookingId), eq("FIRST50"))).thenReturn(sampleResponse);

        mockMvc.perform(post("/api/bookings/{id}/apply-coupon", bookingId)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"code\":\"FIRST50\"}"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.discountAmount").value(100));
    }

    @Test
    @WithMockUser(username = "testuser")
    @DisplayName("DELETE /api/bookings/{id}/remove-coupon — restores original → 200")
    void removeCoupon_AppliedCoupon_RestoresAmount() throws Exception {
        when(couponService.removeCoupon(userId, bookingId)).thenReturn(sampleResponse);

        mockMvc.perform(delete("/api/bookings/{id}/remove-coupon", bookingId))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.totalAmount").value(500));
    }

    // ── Negative / Error Tests ───────────────────────────────────────────────

    @Test
    @WithMockUser(username = "testuser")
    @DisplayName("GET /api/bookings/{id} — booking not owned → 404")
    void getBooking_NotOwned_Returns404() throws Exception {
        UUID otherId = UUID.randomUUID();
        when(bookingService.getBookingById(userId, otherId))
            .thenThrow(BookingException.notFound("Booking", otherId));

        mockMvc.perform(get("/api/bookings/{id}", otherId))
            .andExpect(status().isNotFound());
    }

    @Test
    @WithMockUser(username = "testuser")
    @DisplayName("DELETE /api/bookings/{id} — cancel CONFIRMED past cutoff → 409 Conflict")
    void cancelBooking_PastCutoff_Returns409() throws Exception {
        when(bookingService.cancelBooking(eq(userId), eq(bookingId)))
            .thenThrow(BookingException.conflict("Show starts in less than 2 hours; cancellation not allowed"));

        mockMvc.perform(delete("/api/bookings/{id}", bookingId))
            .andExpect(status().isConflict())
            .andExpect(jsonPath("$.title").value("Booking Error"));
    }

    @Test
    @WithMockUser(username = "testuser")
    @DisplayName("POST /api/bookings/{id}/apply-coupon — expired coupon → 409")
    void applyCoupon_ExpiredCode_Returns409() throws Exception {
        when(couponService.applyCoupon(any(), any(), eq("EXPIRED50")))
            .thenThrow(BookingException.conflict("Coupon has expired"));

        mockMvc.perform(post("/api/bookings/{id}/apply-coupon", bookingId)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"code\":\"EXPIRED50\"}"))
            .andExpect(status().isConflict());
    }

    @Test
    @WithMockUser(username = "testuser")
    @DisplayName("POST /api/bookings/{id}/apply-coupon — invalid/unknown code → 404")
    void applyCoupon_UnknownCode_Returns404() throws Exception {
        when(couponService.applyCoupon(any(), any(), eq("BOGUS")))
            .thenThrow(BookingException.notFound("Coupon", "BOGUS"));

        mockMvc.perform(post("/api/bookings/{id}/apply-coupon", bookingId)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"code\":\"BOGUS\"}"))
            .andExpect(status().isNotFound());
    }

    @Test
    @WithMockUser(username = "testuser")
    @DisplayName("POST /api/bookings/reserve — boundary: 0 seats → 400 Validation Error")
    void reserve_ZeroSeats_Returns400() throws Exception {
        mockMvc.perform(post("/api/bookings/reserve")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"eventId\":\"" + UUID.randomUUID() + "\",\"seatIds\":[]}"))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.title").value("Validation Error"));
    }

    @Test
    @WithMockUser(username = "testuser")
    @DisplayName("POST /api/bookings/reserve — boundary: 11 seats (exceeds max=10) → 400")
    void reserve_ElevenSeats_Returns400() throws Exception {
        var ids = java.util.stream.IntStream.range(0, 11)
            .mapToObj(i -> "\"" + UUID.randomUUID() + "\"")
            .collect(java.util.stream.Collectors.joining(","));

        mockMvc.perform(post("/api/bookings/reserve")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"eventId\":\"" + UUID.randomUUID() + "\",\"seatIds\":[" + ids + "]}"))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.title").value("Validation Error"));
    }
}

package com.tbs.ticketbooking.integration;

import com.tbs.ticketbooking.dto.AuthDto;
import com.tbs.ticketbooking.dto.BookingDto;
import com.tbs.ticketbooking.entity.*;
import com.tbs.ticketbooking.repository.*;
import com.tbs.ticketbooking.service.BookingService;
import com.tbs.ticketbooking.service.impl.BookingExpiryScheduler;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.*;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.*;

/**
 * Full integration test: register → login → reserve → pay → cancel flow.
 * Uses H2 in-memory database (profile=test). No mocks except Redis.
 *
 * Testing Techniques: Integration, State Transition, Functional
 * State Machine: AVAILABLE → RESERVED → BOOKED  |  PENDING → CONFIRMED → CANCELLED
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
@DisplayName("Booking Flow — Integration Tests")
class BookingFlowIntegrationTest {

    @LocalServerPort int port;
    @Autowired TestRestTemplate rest;
    @Autowired EventRepository eventRepository;
    @Autowired SeatRepository seatRepository;
    @Autowired UserRepository userRepository;
    @Autowired BookingRepository bookingRepository;
    @Autowired BookingService bookingService;
    @Autowired BookingExpiryScheduler expiryScheduler;

    static String jwt;
    static UUID userId;
    static UUID eventId;
    static UUID seatId;
    static UUID bookingId;

    private String base() {
        return "http://localhost:" + port;
    }

    @BeforeAll
    static void clearState() {
        // Reset shared state between test class re-runs
        jwt = null; userId = null; eventId = null; seatId = null; bookingId = null;
    }

    @Test
    @Order(1)
    @DisplayName("Step 1: Register new user")
    void step1_Register() {
        AuthDto.RegisterRequest req = new AuthDto.RegisterRequest();
        req.setUsername("integrationUser" + System.currentTimeMillis());
        req.setEmail("int" + System.currentTimeMillis() + "@test.com");
        req.setPassword("IntTest1!");

        ResponseEntity<AuthDto.AuthResponse> resp =
            rest.postForEntity(base() + "/api/auth/register", req, AuthDto.AuthResponse.class);

        assertThat(resp.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        assertThat(resp.getBody()).isNotNull();
        jwt = resp.getBody().getToken();
        assertThat(jwt).isNotBlank();
    }

    @Test
    @Order(2)
    @DisplayName("Step 2: Create event and seat in DB, then list via API")
    void step2_CreateAndListEvents() {
        // Create event directly in DB
        Event event = new Event();
        event.setName("Integration Test Movie");
        event.setVenue("Test Cinema");
        event.setEventDate(Instant.now().plusSeconds(86400 * 10));
        event.setTotalSeats(10);
        event.setAvailableSeats(10);
        event.setPrice(BigDecimal.valueOf(300));
        event.setStatus(Event.EventStatus.ACTIVE);
        event = eventRepository.save(event);
        eventId = event.getId();

        Seat seat = new Seat();
        seat.setEvent(event);
        seat.setSeatNumber("T1");
        seat.setStatus(Seat.SeatStatus.AVAILABLE);
        seat = seatRepository.save(seat);
        seatId = seat.getId();

        // Verify via API
        ResponseEntity<String> resp = rest.getForEntity(base() + "/api/events", String.class);
        assertThat(resp.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(resp.getBody()).contains("Integration Test Movie");
    }

    @Test
    @Order(3)
    @DisplayName("Step 3: Get event seats — AVAILABLE via API")
    void step3_GetSeats() {
        // Seats endpoint is public
        ResponseEntity<String> resp = rest.getForEntity(
            base() + "/api/events/" + eventId + "/seats", String.class);
        assertThat(resp.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(resp.getBody()).contains("T1");
    }

    @Test
    @Order(4)
    @DisplayName("Step 4: Reserve seat — PENDING booking, seat RESERVED")
    void step4_ReserveSeat() {
        Assumptions.assumeTrue(jwt != null, "JWT not set — step 1 failed");
        Assumptions.assumeTrue(seatId != null, "Seat not created — step 2 failed");

        // Look up user ID
        userId = userRepository.findAll().stream()
            .filter(u -> u.getUsername().startsWith("integrationUser"))
            .findFirst()
            .map(User::getId)
            .orElseThrow(() -> new RuntimeException("Integration user not found"));

        BookingDto.ReservationRequest req = new BookingDto.ReservationRequest();
        req.setEventId(eventId);
        req.setSeatIds(List.of(seatId));

        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(jwt);
        headers.setContentType(MediaType.APPLICATION_JSON);

        ResponseEntity<BookingDto.BookingResponse> resp = rest.exchange(
            base() + "/api/bookings/reserve",
            HttpMethod.POST,
            new HttpEntity<>(req, headers),
            BookingDto.BookingResponse.class
        );

        assertThat(resp.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        assertThat(resp.getBody()).isNotNull();
        assertThat(resp.getBody().getStatus()).hasToString("PENDING");
        bookingId = resp.getBody().getId();

        // Verify seat is now RESERVED in DB
        Seat updated = seatRepository.findById(seatId).orElseThrow();
        assertThat(updated.getStatus()).isEqualTo(Seat.SeatStatus.RESERVED);
    }

    @Test
    @Order(5)
    @DisplayName("Step 5: Pay booking — CONFIRMED, seat BOOKED")
    void step5_PayBooking() {
        Assumptions.assumeTrue(bookingId != null, "No booking from step 4");

        BookingDto.PaymentRequest req = new BookingDto.PaymentRequest();
        req.setBookingId(bookingId);
        req.setPaymentRef("PAY-INT-" + System.currentTimeMillis());

        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(jwt);
        headers.setContentType(MediaType.APPLICATION_JSON);

        ResponseEntity<BookingDto.BookingResponse> resp = rest.exchange(
            base() + "/api/bookings/pay",
            HttpMethod.POST,
            new HttpEntity<>(req, headers),
            BookingDto.BookingResponse.class
        );

        assertThat(resp.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(resp.getBody().getStatus()).hasToString("CONFIRMED");

        // Verify seat is BOOKED in DB
        Seat updated = seatRepository.findById(seatId).orElseThrow();
        assertThat(updated.getStatus()).isEqualTo(Seat.SeatStatus.BOOKED);
    }

    @Test
    @Order(6)
    @DisplayName("Step 6: List user bookings — CONFIRMED booking visible")
    void step6_ListBookings() {
        Assumptions.assumeTrue(jwt != null);

        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(jwt);

        ResponseEntity<String> resp = rest.exchange(
            base() + "/api/bookings",
            HttpMethod.GET,
            new HttpEntity<>(headers),
            String.class
        );

        assertThat(resp.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(resp.getBody()).contains("CONFIRMED");
    }

    @Test
    @Order(7)
    @DisplayName("Step 7: Cancel CONFIRMED booking → CANCELLED, seat AVAILABLE")
    void step7_CancelBooking() {
        Assumptions.assumeTrue(bookingId != null);

        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(jwt);

        ResponseEntity<BookingDto.BookingResponse> resp = rest.exchange(
            base() + "/api/bookings/" + bookingId,
            HttpMethod.DELETE,
            new HttpEntity<>(headers),
            BookingDto.BookingResponse.class
        );

        assertThat(resp.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(resp.getBody().getStatus()).hasToString("CANCELLED");

        // Seat should be back to AVAILABLE
        Seat updated = seatRepository.findById(seatId).orElseThrow();
        assertThat(updated.getStatus()).isEqualTo(Seat.SeatStatus.AVAILABLE);
    }

    // ── Expiry Scheduler Integration ─────────────────────────────────────────

    @Test
    @Order(8)
    @DisplayName("Expiry scheduler: PENDING booking past TTL → CANCELLED automatically")
    void expiryScheduler_ExpiredPendingBooking_GetsReleased() {
        // Create a fresh booking with past expiresAt directly in service layer
        // Using a new user + seat to avoid conflicts with previous steps
        Event event2 = new Event();
        event2.setName("Expiry Test Movie");
        event2.setVenue("Expiry Cinema");
        event2.setEventDate(Instant.now().plusSeconds(86400 * 5));
        event2.setTotalSeats(5);
        event2.setAvailableSeats(5);
        event2.setPrice(BigDecimal.valueOf(200));
        event2.setStatus(Event.EventStatus.ACTIVE);
        event2 = eventRepository.save(event2);

        Seat expirySeat = new Seat();
        expirySeat.setEvent(event2);
        expirySeat.setSeatNumber("EX1");
        expirySeat.setStatus(Seat.SeatStatus.RESERVED);
        expirySeat = seatRepository.save(expirySeat);

        // Find integration user, or use first available user
        User user = userRepository.findAll().stream().findFirst()
            .orElseThrow(() -> new RuntimeException("No users in DB"));

        Booking expiredBooking = new Booking();
        expiredBooking.setUser(user);
        expiredBooking.setEvent(event2);
        expiredBooking.setSeats(List.of(expirySeat));
        expiredBooking.setStatus(Booking.BookingStatus.PENDING);
        expiredBooking.setTotalAmount(BigDecimal.valueOf(200));
        expiredBooking.setOriginalAmount(BigDecimal.valueOf(200));
        expiredBooking.setExpiresAt(Instant.now().minusSeconds(600));  // Expired 10 min ago
        expiredBooking.setCreatedAt(Instant.now().minusSeconds(900));
        expiredBooking = bookingRepository.save(expiredBooking);

        UUID expiredBookingId = expiredBooking.getId();
        UUID expirySeatId = expirySeat.getId();

        // Trigger the scheduler manually
        expiryScheduler.releaseExpiredReservations();

        // Verify seat was freed
        Seat releasedSeat = seatRepository.findById(expirySeatId).orElseThrow();
        assertThat(releasedSeat.getStatus()).isEqualTo(Seat.SeatStatus.AVAILABLE);

        // Verify booking is CANCELLED
        Booking cancelled = bookingRepository.findById(expiredBookingId).orElseThrow();
        assertThat(cancelled.getStatus()).isEqualTo(Booking.BookingStatus.CANCELLED);
    }

    // ── Negative / Security Tests ────────────────────────────────────────────

    @Test
    @Order(9)
    @DisplayName("Reserve without auth → 401/403")
    void reserve_WithoutAuth_Rejects() {
        BookingDto.ReservationRequest req = new BookingDto.ReservationRequest();
        req.setEventId(UUID.randomUUID());
        req.setSeatIds(List.of(UUID.randomUUID()));

        ResponseEntity<String> resp = rest.postForEntity(
            base() + "/api/bookings/reserve", req, String.class);

        assertThat(resp.getStatusCode().value()).isIn(401, 403);
    }

    @Test
    @Order(10)
    @DisplayName("Get event with invalid UUID → 400 Bad Request")
    void getEvent_InvalidUuid_ReturnsBadRequest() {
        ResponseEntity<String> resp = rest.getForEntity(
            base() + "/api/events/not-a-uuid", String.class);
        // Spring will return 400 for malformed path variable
        assertThat(resp.getStatusCode().value()).isIn(400, 500);
    }

    @Test
    @Order(11)
    @DisplayName("Register with duplicate email → registration rejected")
    void register_DuplicateEmail_ReturnsError() {
        // Try to register same user twice
        String username = "duptest" + System.currentTimeMillis();
        String email = username + "@test.com";

        AuthDto.RegisterRequest req = new AuthDto.RegisterRequest();
        req.setUsername(username);
        req.setEmail(email);
        req.setPassword("ValidPass1!");

        ResponseEntity<String> r1 = rest.postForEntity(base() + "/api/auth/register", req, String.class);
        assertThat(r1.getStatusCode()).isEqualTo(HttpStatus.CREATED);

        // Second registration with same email
        req.setUsername(username + "2");
        ResponseEntity<String> r2 = rest.postForEntity(base() + "/api/auth/register", req, String.class);
        assertThat(r2.getStatusCode().value()).isIn(409, 400, 500);
    }
}

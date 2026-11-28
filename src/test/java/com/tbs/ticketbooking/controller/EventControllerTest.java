package com.tbs.ticketbooking.controller;

import com.tbs.ticketbooking.config.JwtTokenProvider;
import com.tbs.ticketbooking.config.SecurityConfig;
import com.tbs.ticketbooking.entity.Event;
import com.tbs.ticketbooking.exception.BookingException;
import com.tbs.ticketbooking.service.impl.EventServiceImpl;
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

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/**
 * Controller slice tests for EventController.
 * Verifies public access rules, pagination, and error responses.
 *
 * Testing Techniques: Functional, Security, Negative, Boundary
 */
@WebMvcTest(controllers = EventController.class)
@Import(SecurityConfig.class)
@ActiveProfiles("test")
@DisplayName("EventController — Slice Tests")
class EventControllerTest {

    @Autowired MockMvc mockMvc;

    @MockBean EventServiceImpl eventService;
    @MockBean JwtTokenProvider jwtTokenProvider;
    @MockBean com.tbs.ticketbooking.config.CustomUserDetailsService userDetailsService;

    private Event sampleEvent;
    private UUID eventId;

    @BeforeEach
    void setUp() {
        eventId = UUID.randomUUID();
        sampleEvent = new Event();
        sampleEvent.setId(eventId);
        sampleEvent.setName("Test Movie");
        sampleEvent.setVenue("PVR Mall");
        sampleEvent.setEventDate(Instant.now().plusSeconds(86400));
        sampleEvent.setTotalSeats(100);
        sampleEvent.setAvailableSeats(80);
        sampleEvent.setPrice(java.math.BigDecimal.valueOf(250));
        sampleEvent.setStatus(Event.EventStatus.ACTIVE);
    }

    // ── Public Endpoints ─────────────────────────────────────────────────────

    @Test
    @DisplayName("GET /api/events — no auth required → 200 with page")
    void listEvents_NoAuth_Returns200() throws Exception {
        when(eventService.getAvailableEvents(any())).thenReturn(new PageImpl<>(List.of(sampleEvent)));

        mockMvc.perform(get("/api/events").accept(MediaType.APPLICATION_JSON))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.content[0].name").value("Test Movie"));
    }

    @Test
    @DisplayName("GET /api/events — pagination parameters respected")
    void listEvents_WithPagination_UsesParams() throws Exception {
        when(eventService.getAvailableEvents(any())).thenReturn(new PageImpl<>(List.of()));

        mockMvc.perform(get("/api/events").param("page", "0").param("size", "5"))
            .andExpect(status().isOk());
    }

    @Test
    @DisplayName("GET /api/events/{id} — valid ID → 200 event")
    void getEvent_ValidId_Returns200() throws Exception {
        when(eventService.getEventById(eventId)).thenReturn(sampleEvent);

        mockMvc.perform(get("/api/events/{id}", eventId))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.name").value("Test Movie"))
            .andExpect(jsonPath("$.availableSeats").value(80));
    }

    @Test
    @DisplayName("GET /api/events/{id} — unknown ID → 404 Not Found")
    void getEvent_UnknownId_Returns404() throws Exception {
        UUID unknown = UUID.randomUUID();
        when(eventService.getEventById(unknown)).thenThrow(BookingException.notFound("Event", unknown));

        mockMvc.perform(get("/api/events/{id}", unknown))
            .andExpect(status().isNotFound())
            .andExpect(jsonPath("$.title").value("Booking Error"));
    }

    @Test
    @DisplayName("GET /api/events/{id}/seats — public access → 200 seat list")
    void getSeats_PublicAccess_Returns200() throws Exception {
        var seat = new com.tbs.ticketbooking.entity.Seat();
        seat.setId(UUID.randomUUID());
        seat.setSeatNumber("A1");
        seat.setStatus(com.tbs.ticketbooking.entity.Seat.SeatStatus.AVAILABLE);

        when(eventService.getAvailableSeats(eventId)).thenReturn(List.of(seat));

        mockMvc.perform(get("/api/events/{id}/seats", eventId))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$[0].seatNumber").value("A1"));
    }

    @Test
    @DisplayName("GET /api/events/movie/{tmdbId}/showtimes — public → 200")
    void getShowtimes_PublicAccess_Returns200() throws Exception {
        when(eventService.getShowtimesByTmdbId(12345L)).thenReturn(List.of(sampleEvent));

        mockMvc.perform(get("/api/events/movie/12345/showtimes"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$[0].name").value("Test Movie"));
    }

    // ── Admin Endpoint Security ───────────────────────────────────────────────

    @Test
    @DisplayName("POST /api/events — unauthenticated → 401/403")
    void createEvent_Unauthenticated_RejectsRequest() throws Exception {
        mockMvc.perform(post("/api/events")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"title\":\"Hack\"}"))
            .andExpect(result ->
                org.junit.jupiter.api.Assertions.assertTrue(
                    result.getResponse().getStatus() == 401
                    || result.getResponse().getStatus() == 403
                ));
    }

    @Test
    @WithMockUser(roles = "USER")
    @DisplayName("POST /api/events — USER role → 403 Forbidden")
    void createEvent_UserRole_Returns403() throws Exception {
        mockMvc.perform(post("/api/events")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"title\":\"Hack\"}"))
            .andExpect(status().isForbidden());
    }

    @Test
    @WithMockUser(roles = "ADMIN")
    @DisplayName("POST /api/events — ADMIN role → 201 Created")
    void createEvent_AdminRole_Returns201() throws Exception {
        when(eventService.createEvent(any())).thenReturn(sampleEvent);

        mockMvc.perform(post("/api/events")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\":\"New Movie\",\"venue\":\"PVR\",\"totalSeats\":100,\"availableSeats\":100,\"price\":250}"))
            .andExpect(status().isCreated());
    }
}

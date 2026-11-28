package com.tbs.ticketbooking.service;

import com.tbs.ticketbooking.entity.Event;
import com.tbs.ticketbooking.entity.Seat;
import com.tbs.ticketbooking.exception.BookingException;
import com.tbs.ticketbooking.repository.EventRepository;
import com.tbs.ticketbooking.repository.SeatRepository;
import com.tbs.ticketbooking.service.impl.BookingExpiryScheduler;
import com.tbs.ticketbooking.service.impl.EventServiceImpl;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * Unit tests for EventServiceImpl.
 * Testing Techniques: Functional, Negative, Boundary
 */
@ExtendWith(MockitoExtension.class)
@DisplayName("EventServiceImpl — Unit Tests")
class EventServiceImplTest {

    @Mock EventRepository eventRepository;
    @Mock SeatRepository seatRepository;
    @Mock BookingExpiryScheduler bookingExpiryScheduler;

    @InjectMocks EventServiceImpl eventService;

    private UUID eventId;
    private Event activeEvent;

    @BeforeEach
    void setUp() {
        eventId = UUID.randomUUID();
        activeEvent = new Event();
        activeEvent.setId(eventId);
        activeEvent.setName("Avengers: Endgame");
        activeEvent.setVenue("IMAX Bangalore");
        activeEvent.setEventDate(Instant.now().plusSeconds(86400 * 7));
        activeEvent.setTotalSeats(200);
        activeEvent.setAvailableSeats(150);
        activeEvent.setPrice(BigDecimal.valueOf(400));
        activeEvent.setStatus(Event.EventStatus.ACTIVE);
    }

    // ── getAvailableEvents ───────────────────────────────────────────────────

    @Test
    @DisplayName("getAvailableEvents — returns paged active events")
    void getAvailableEvents_ReturnsPage() {
        PageRequest pg = PageRequest.of(0, 10);
        when(eventRepository.findByStatus(Event.EventStatus.ACTIVE, pg))
            .thenReturn(new PageImpl<>(List.of(activeEvent)));

        Page<Event> result = eventService.getAvailableEvents(pg);

        assertThat(result.getContent()).hasSize(1);
        assertThat(result.getContent().get(0).getName()).isEqualTo("Avengers: Endgame");
    }

    @Test
    @DisplayName("getAvailableEvents — empty result when no events")
    void getAvailableEvents_Empty_ReturnsEmptyPage() {
        PageRequest pg = PageRequest.of(0, 10);
        when(eventRepository.findByStatus(Event.EventStatus.ACTIVE, pg))
            .thenReturn(new PageImpl<>(List.of()));

        Page<Event> result = eventService.getAvailableEvents(pg);

        assertThat(result.getContent()).isEmpty();
        assertThat(result.getTotalElements()).isZero();
    }

    // ── getEventById ─────────────────────────────────────────────────────────

    @Test
    @DisplayName("getEventById — valid ID → returns event")
    void getEventById_ValidId_ReturnsEvent() {
        when(eventRepository.findById(eventId)).thenReturn(Optional.of(activeEvent));

        Event found = eventService.getEventById(eventId);

        assertThat(found.getId()).isEqualTo(eventId);
        assertThat(found.getName()).isEqualTo("Avengers: Endgame");
    }

    @Test
    @DisplayName("getEventById — unknown ID → throws NOT_FOUND BookingException")
    void getEventById_UnknownId_ThrowsNotFound() {
        UUID unknown = UUID.randomUUID();
        when(eventRepository.findById(unknown)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> eventService.getEventById(unknown))
            .isInstanceOf(BookingException.class)
            .satisfies(e -> assertThat(((BookingException) e).getStatus()).isEqualTo(HttpStatus.NOT_FOUND));
    }

    // ── getAvailableSeats ────────────────────────────────────────────────────

    @Test
    @DisplayName("getAvailableSeats — triggers expiry scheduler, returns all seats")
    void getAvailableSeats_TriggersSchedulerAndReturnsSeats() {
        when(eventRepository.findById(eventId)).thenReturn(Optional.of(activeEvent));

        Seat s1 = new Seat(); s1.setId(UUID.randomUUID()); s1.setSeatNumber("A1");
        s1.setStatus(Seat.SeatStatus.AVAILABLE);

        Seat s2 = new Seat(); s2.setId(UUID.randomUUID()); s2.setSeatNumber("A2");
        s2.setStatus(Seat.SeatStatus.BOOKED);

        when(seatRepository.findByEventId(eventId)).thenReturn(List.of(s1, s2));

        List<Seat> seats = eventService.getAvailableSeats(eventId);

        assertThat(seats).hasSize(2);
        verify(bookingExpiryScheduler, times(1)).releaseExpiredReservations();
    }

    @Test
    @DisplayName("getAvailableSeats — event not found → throws BookingException")
    void getAvailableSeats_UnknownEvent_ThrowsNotFound() {
        UUID bad = UUID.randomUUID();
        when(eventRepository.findById(bad)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> eventService.getAvailableSeats(bad))
            .isInstanceOf(BookingException.class);
    }

    @Test
    @DisplayName("getAvailableSeats — scheduler exception is swallowed silently")
    void getAvailableSeats_SchedulerThrows_IsIgnored() {
        when(eventRepository.findById(eventId)).thenReturn(Optional.of(activeEvent));
        doThrow(new RuntimeException("Redis down")).when(bookingExpiryScheduler).releaseExpiredReservations();
        when(seatRepository.findByEventId(eventId)).thenReturn(List.of());

        // Should not throw even if scheduler fails
        assertThatCode(() -> eventService.getAvailableSeats(eventId)).doesNotThrowAnyException();
    }

    // ── getShowtimesByTmdbId ─────────────────────────────────────────────────

    @Test
    @DisplayName("getShowtimesByTmdbId — returns showtimes for TMDB movie")
    void getShowtimesByTmdbId_ValidTmdbId_ReturnsList() {
        activeEvent.setTmdbId(12345L);
        when(eventRepository.findByTmdbIdAndStatusOrderByEventDateAsc(12345L, Event.EventStatus.ACTIVE))
            .thenReturn(List.of(activeEvent));

        List<Event> result = eventService.getShowtimesByTmdbId(12345L);

        assertThat(result).hasSize(1);
        assertThat(result.get(0).getTmdbId()).isEqualTo(12345L);
    }

    @Test
    @DisplayName("getShowtimesByTmdbId — unknown TMDB ID → empty list")
    void getShowtimesByTmdbId_Unknown_ReturnsEmpty() {
        when(eventRepository.findByTmdbIdAndStatusOrderByEventDateAsc(99999L, Event.EventStatus.ACTIVE))
            .thenReturn(List.of());

        List<Event> result = eventService.getShowtimesByTmdbId(99999L);

        assertThat(result).isEmpty();
    }

    // ── createEvent ──────────────────────────────────────────────────────────

    @Test
    @DisplayName("createEvent — saves and returns event")
    void createEvent_ValidEvent_Saved() {
        when(eventRepository.save(activeEvent)).thenReturn(activeEvent);

        Event saved = eventService.createEvent(activeEvent);

        assertThat(saved.getName()).isEqualTo("Avengers: Endgame");
        verify(eventRepository, times(1)).save(activeEvent);
    }
}

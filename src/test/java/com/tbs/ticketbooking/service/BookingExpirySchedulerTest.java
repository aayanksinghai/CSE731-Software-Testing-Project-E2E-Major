package com.tbs.ticketbooking.service;

import com.tbs.ticketbooking.entity.Booking;
import com.tbs.ticketbooking.entity.Event;
import com.tbs.ticketbooking.entity.Seat;
import com.tbs.ticketbooking.repository.BookingRepository;
import com.tbs.ticketbooking.repository.SeatRepository;
import com.tbs.ticketbooking.service.impl.BookingExpiryScheduler;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.*;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * Unit tests for BookingExpiryScheduler.
 * Testing Techniques: State Transition, Functional, Boundary
 *
 * State Machine:
 *   RESERVED seat + PENDING booking + past expiresAt → AVAILABLE seat + CANCELLED booking
 */
@ExtendWith(MockitoExtension.class)
@DisplayName("BookingExpiryScheduler — Unit Tests")
class BookingExpirySchedulerTest {

    @Mock BookingRepository bookingRepository;
    @Mock SeatRepository seatRepository;

    @InjectMocks BookingExpiryScheduler scheduler;

    @Captor ArgumentCaptor<List<UUID>> idCaptor;

    private Booking buildExpiredBooking(Seat.SeatStatus seatStatus) {
        Event event = new Event();
        event.setId(UUID.randomUUID());
        event.setAvailableSeats(50);
        event.setTotalSeats(100);
        event.setStatus(Event.EventStatus.ACTIVE);
        event.setPrice(BigDecimal.valueOf(250));

        Seat seat = new Seat();
        seat.setId(UUID.randomUUID());
        seat.setSeatNumber("B5");
        seat.setStatus(seatStatus);

        Booking booking = new Booking();
        booking.setId(UUID.randomUUID());
        booking.setStatus(Booking.BookingStatus.PENDING);
        booking.setExpiresAt(Instant.now().minusSeconds(300));  // expired 5 min ago
        booking.setEvent(event);
        List<Seat> seats = new ArrayList<>();
        seats.add(seat);
        booking.setSeats(seats);
        booking.setTotalAmount(BigDecimal.valueOf(250));

        return booking;
    }

    // ── Core Expiry Logic ────────────────────────────────────────────────────

    @Test
    @DisplayName("releaseExpiredReservations — RESERVED seat → becomes AVAILABLE, booking CANCELLED")
    void release_ReservedSeat_TransitionsToAvailable() {
        Booking expired = buildExpiredBooking(Seat.SeatStatus.RESERVED);
        UUID bookingId = expired.getId();
        Seat seat = expired.getSeats().get(0);
        int initAvailable = expired.getEvent().getAvailableSeats();

        when(bookingRepository.findExpiredPendingBookings(any(Instant.class)))
            .thenReturn(List.of(expired));
        when(seatRepository.saveAll(anyList())).thenAnswer(inv -> inv.getArgument(0));

        scheduler.releaseExpiredReservations();

        // Seat status changed
        assertThat(seat.getStatus()).isEqualTo(Seat.SeatStatus.AVAILABLE);
        // Booking status changed
        assertThat(expired.getStatus()).isEqualTo(Booking.BookingStatus.CANCELLED);
        assertThat(expired.getCancelledAt()).isNotNull();
        // Available seats restored
        assertThat(expired.getEvent().getAvailableSeats()).isEqualTo(initAvailable + 1);
        // Repositories called
        verify(seatRepository).saveAll(anyList());
        verify(bookingRepository).bulkUpdateStatus(idCaptor.capture(), eq(Booking.BookingStatus.CANCELLED), any());
        assertThat(idCaptor.getValue()).contains(bookingId);
    }

    @Test
    @DisplayName("releaseExpiredReservations — no expired bookings → does nothing")
    void release_NoExpiredBookings_NoOp() {
        when(bookingRepository.findExpiredPendingBookings(any(Instant.class)))
            .thenReturn(List.of());

        scheduler.releaseExpiredReservations();

        verify(seatRepository, never()).saveAll(anyList());
        verify(bookingRepository, never()).bulkUpdateStatus(any(), any(), any());
    }

    @Test
    @DisplayName("releaseExpiredReservations — BOOKED seat NOT released (guard filter)")
    void release_BookedSeat_NotReleased() {
        // Seat already BOOKED (payment succeeded) — should not be touched
        Booking expired = buildExpiredBooking(Seat.SeatStatus.BOOKED);

        when(bookingRepository.findExpiredPendingBookings(any(Instant.class)))
            .thenReturn(List.of(expired));

        scheduler.releaseExpiredReservations();

        // saveAll is never called because no RESERVED seats to change
        verify(seatRepository, never()).saveAll(anyList());
        // But booking status still cancelled
        assertThat(expired.getStatus()).isEqualTo(Booking.BookingStatus.CANCELLED);
    }

    @Test
    @DisplayName("releaseExpiredReservations — SOLD_OUT event → reverts to ACTIVE")
    void release_SoldOutEvent_ReactivatesEvent() {
        Booking expired = buildExpiredBooking(Seat.SeatStatus.RESERVED);
        expired.getEvent().setStatus(Event.EventStatus.SOLD_OUT);
        expired.getEvent().setAvailableSeats(0);

        when(bookingRepository.findExpiredPendingBookings(any(Instant.class)))
            .thenReturn(List.of(expired));
        when(seatRepository.saveAll(anyList())).thenAnswer(inv -> inv.getArgument(0));

        scheduler.releaseExpiredReservations();

        assertThat(expired.getEvent().getStatus()).isEqualTo(Event.EventStatus.ACTIVE);
        assertThat(expired.getEvent().getAvailableSeats()).isEqualTo(1);
    }

    @Test
    @DisplayName("releaseExpiredReservations — multiple expired bookings all cancelled")
    void release_MultipleExpiredBookings_AllCancelled() {
        Booking b1 = buildExpiredBooking(Seat.SeatStatus.RESERVED);
        Booking b2 = buildExpiredBooking(Seat.SeatStatus.RESERVED);

        when(bookingRepository.findExpiredPendingBookings(any(Instant.class)))
            .thenReturn(List.of(b1, b2));
        when(seatRepository.saveAll(anyList())).thenAnswer(inv -> inv.getArgument(0));

        scheduler.releaseExpiredReservations();

        assertThat(b1.getStatus()).isEqualTo(Booking.BookingStatus.CANCELLED);
        assertThat(b2.getStatus()).isEqualTo(Booking.BookingStatus.CANCELLED);
        verify(bookingRepository).bulkUpdateStatus(idCaptor.capture(), eq(Booking.BookingStatus.CANCELLED), any());
        assertThat(idCaptor.getValue()).containsExactlyInAnyOrder(b1.getId(), b2.getId());
    }
}

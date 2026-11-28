package com.tbs.ticketbooking.config;

import com.tbs.ticketbooking.entity.Event;
import com.tbs.ticketbooking.entity.Seat;
import com.tbs.ticketbooking.repository.EventRepository;
import com.tbs.ticketbooking.repository.SeatRepository;
import com.tbs.ticketbooking.service.TmdbSyncService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.CommandLineRunner;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;

/**
 * Seeds a handful of demo events (with seats) into the database on startup
 * when the database is empty.
 *
 * Active on the default profile only (i.e. NOT when "prod" is active),
 * so it never touches a production PostgreSQL database.
 */
@Component
@Profile("!prod")
@RequiredArgsConstructor
@Slf4j
public class DatabaseSeeder implements CommandLineRunner {

    private final EventRepository eventRepository;
    private final SeatRepository  seatRepository;
    private final TmdbSyncService tmdbSyncService;
    private final com.tbs.ticketbooking.repository.CouponRepository couponRepository;

    @Override
    @Transactional
    public void run(String... args) {
        seedCouponsIfEmpty();

        if (eventRepository.count() > 0) {
            log.info("Database already seeded with {} event(s). Preserving existing events and bookings.", eventRepository.count());
            return;
        }

        log.info("Seeding demo events from TMDB…");
        List<Event> movies = tmdbSyncService.fetchNowPlaying();
        
        if (movies.isEmpty()) {
            log.warn("No movies fetched from TMDB. Falling back to hardcoded demo events.");
            seed("Cricket World Cup Final",
                 "ICC Cricket World Cup 2025 Final Match",
                 "Wankhede Stadium, Mumbai",
                 30, 100, new BigDecimal("2500.00"),
                 "https://images.unsplash.com/photo-1540747913346-19e32dc3e97e?auto=format&fit=crop&w=500&q=80");

            seed("Coldplay India Tour",
                 "Music of the Spheres World Tour",
                 "DY Patil Stadium, Navi Mumbai",
                 15, 50,  new BigDecimal("8000.00"),
                 "https://images.unsplash.com/photo-1470225620780-dba8ba36b745?auto=format&fit=crop&w=500&q=80");

            seed("Tech Summit 2025",
                 "Annual technology conference",
                 "Bangalore International Centre",
                 7, 200,  new BigDecimal("500.00"),
                 "https://images.unsplash.com/photo-1540575467063-178a50c2df87?auto=format&fit=crop&w=500&q=80");
            return;
        }

        for (Event movie : movies) {
            Event savedEvent = eventRepository.save(movie);
            int seatCount = movie.getTotalSeats();
            
            int seatsPerRow = 20;
            char[] rows = {'A', 'B', 'C', 'D', 'E'};
            List<Seat> seats = new ArrayList<>();
            for (char row : rows) {
                for (int i = 1; i <= seatsPerRow; i++) {
                    seats.add(Seat.builder()
                            .event(savedEvent)
                            .seatNumber(row + String.valueOf(i))
                            .section("Main")
                            .seatType(Seat.SeatType.STANDARD)
                            .status(Seat.SeatStatus.AVAILABLE)
                            .build());
                }
            }
            seatRepository.saveAll(seats);
            log.info("  ✓ {} – {} seats", savedEvent.getName(), seatCount);
        }

        log.info("Demo seed complete.");
    }

    private void seed(String name, String description, String venue,
                      int daysFromNow, int seatCount, BigDecimal price, String imageUrl) {

        Event event = Event.builder()
                .name(name)
                .description(description)
                .venue(venue)
                .eventDate(Instant.now().plus(daysFromNow, ChronoUnit.DAYS))
                .totalSeats(seatCount)
                .availableSeats(seatCount)
                .price(price)
                .status(Event.EventStatus.ACTIVE)
                .imageUrl(imageUrl)
                .build();
        event = eventRepository.save(event);

        List<Seat> seats = new ArrayList<>(seatCount);
        for (int i = 1; i <= seatCount; i++) {
            seats.add(Seat.builder()
                    .event(event)
                    .seatNumber("A" + i)
                    .section("Main")
                    .seatType(Seat.SeatType.STANDARD)
                    .status(Seat.SeatStatus.AVAILABLE)
                    .build());
        }
        seatRepository.saveAll(seats);
        log.info("  ✓ {} – {} seats", name, seatCount);
    }

    private void seedCouponsIfEmpty() {
        if (couponRepository.count() > 0) {
            log.info("Coupons already seeded ({} coupons exist).", couponRepository.count());
            return;
        }

        List<com.tbs.ticketbooking.entity.Coupon> demoCoupons = List.of(
            com.tbs.ticketbooking.entity.Coupon.builder()
                .code("FIRST50")
                .description("50% off up to ₹150 on orders above ₹200 (Welcome Offer)")
                .discountType(com.tbs.ticketbooking.entity.Coupon.DiscountType.PERCENTAGE)
                .discountValue(BigDecimal.valueOf(50.00))
                .maxDiscountAmount(BigDecimal.valueOf(150.00))
                .minOrderAmount(BigDecimal.valueOf(200.00))
                .maxUsesPerUser(1)
                .validFrom(Instant.now().minus(1, ChronoUnit.DAYS))
                .validUntil(Instant.now().plus(365, ChronoUnit.DAYS))
                .active(true)
                .build(),
            com.tbs.ticketbooking.entity.Coupon.builder()
                .code("STUDENT20")
                .description("20% off up to ₹100 for Students on orders above ₹150")
                .discountType(com.tbs.ticketbooking.entity.Coupon.DiscountType.PERCENTAGE)
                .discountValue(BigDecimal.valueOf(20.00))
                .maxDiscountAmount(BigDecimal.valueOf(100.00))
                .minOrderAmount(BigDecimal.valueOf(150.00))
                .maxUsesPerUser(2)
                .validFrom(Instant.now().minus(1, ChronoUnit.DAYS))
                .validUntil(Instant.now().plus(365, ChronoUnit.DAYS))
                .active(true)
                .build(),
            com.tbs.ticketbooking.entity.Coupon.builder()
                .code("FLAT100")
                .description("Flat ₹100 off on blockbuster bookings above ₹400")
                .discountType(com.tbs.ticketbooking.entity.Coupon.DiscountType.FLAT)
                .discountValue(BigDecimal.valueOf(100.00))
                .maxDiscountAmount(null)
                .minOrderAmount(BigDecimal.valueOf(400.00))
                .maxUsesPerUser(1)
                .validFrom(Instant.now().minus(1, ChronoUnit.DAYS))
                .validUntil(Instant.now().plus(365, ChronoUnit.DAYS))
                .active(true)
                .build(),
            com.tbs.ticketbooking.entity.Coupon.builder()
                .code("BIGSPENDER")
                .description("Flat ₹300 off on VIP/Group orders above ₹1000")
                .discountType(com.tbs.ticketbooking.entity.Coupon.DiscountType.FLAT)
                .discountValue(BigDecimal.valueOf(300.00))
                .maxDiscountAmount(null)
                .minOrderAmount(BigDecimal.valueOf(1000.00))
                .maxUsesPerUser(1)
                .validFrom(Instant.now().minus(1, ChronoUnit.DAYS))
                .validUntil(Instant.now().plus(365, ChronoUnit.DAYS))
                .active(true)
                .build(),
            com.tbs.ticketbooking.entity.Coupon.builder()
                .code("EXPIRED50")
                .description("Expired summer discount (for BVA testing)")
                .discountType(com.tbs.ticketbooking.entity.Coupon.DiscountType.PERCENTAGE)
                .discountValue(BigDecimal.valueOf(50.00))
                .maxDiscountAmount(BigDecimal.valueOf(150.00))
                .minOrderAmount(BigDecimal.valueOf(100.00))
                .maxUsesPerUser(1)
                .validFrom(Instant.now().minus(30, ChronoUnit.DAYS))
                .validUntil(Instant.now().minus(2, ChronoUnit.DAYS))
                .active(true)
                .build()
        );

        couponRepository.saveAll(demoCoupons);
        log.info("Seeded {} demo coupons successfully.", demoCoupons.size());
    }
}

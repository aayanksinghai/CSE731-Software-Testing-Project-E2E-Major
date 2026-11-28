package com.tbs.ticketbooking.service;

import com.tbs.ticketbooking.dto.BookingDto;
import com.tbs.ticketbooking.entity.Booking;
import com.tbs.ticketbooking.entity.Coupon;
import com.tbs.ticketbooking.entity.User;
import com.tbs.ticketbooking.exception.BookingException;
import com.tbs.ticketbooking.repository.BookingRepository;
import com.tbs.ticketbooking.repository.CouponRepository;
import com.tbs.ticketbooking.repository.CouponUsageRepository;
import com.tbs.ticketbooking.service.impl.BookingServiceImpl;
import com.tbs.ticketbooking.service.impl.CouponServiceImpl;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class CouponServiceImplTest {

    @Mock private BookingRepository bookingRepository;
    @Mock private CouponRepository couponRepository;
    @Mock private CouponUsageRepository couponUsageRepository;
    @Mock private BookingServiceImpl bookingServiceImpl;

    @InjectMocks
    private CouponServiceImpl couponService;

    private UUID userId;
    private UUID bookingId;
    private User user;
    private Booking booking;

    @BeforeEach
    void setUp() {
        userId = UUID.randomUUID();
        bookingId = UUID.randomUUID();

        user = User.builder()
                .id(userId)
                .username("alice")
                .email("alice@example.com")
                .role(User.Role.USER)
                .build();

        booking = Booking.builder()
                .id(bookingId)
                .user(user)
                .status(Booking.BookingStatus.PENDING)
                .originalAmount(BigDecimal.valueOf(400.00))
                .totalAmount(BigDecimal.valueOf(400.00))
                .discountAmount(BigDecimal.ZERO)
                .build();
    }

    // =========================================================================
    // EQUIVALENCE PARTITIONING (EP)
    // =========================================================================
    @Nested
    @DisplayName("Equivalence Partitioning: Valid vs Invalid/Inactive Codes")
    class EquivalencePartitioningTests {

        @Test
        @DisplayName("EP - Valid code: calculates percentage discount correctly")
        void applyCoupon_validPercentage_success() {
            Coupon coupon = Coupon.builder()
                    .code("STUDENT20")
                    .discountType(Coupon.DiscountType.PERCENTAGE)
                    .discountValue(BigDecimal.valueOf(20.00))
                    .maxDiscountAmount(BigDecimal.valueOf(100.00))
                    .minOrderAmount(BigDecimal.valueOf(150.00))
                    .maxUsesPerUser(1)
                    .active(true)
                    .build();

            when(bookingRepository.findByIdAndUserId(bookingId, userId)).thenReturn(Optional.of(booking));
            when(couponRepository.findByCodeIgnoreCase("STUDENT20")).thenReturn(Optional.of(coupon));
            when(couponUsageRepository.countByCouponAndUser(coupon, user)).thenReturn(0L);
            when(bookingRepository.save(any(Booking.class))).thenAnswer(i -> i.getArgument(0));

            BookingDto.BookingResponse dummyResponse = new BookingDto.BookingResponse();
            dummyResponse.setDiscountAmount(BigDecimal.valueOf(80.00));
            dummyResponse.setTotalAmount(BigDecimal.valueOf(320.00));
            dummyResponse.setCouponCode("STUDENT20");
            when(bookingServiceImpl.toResponse(any(Booking.class))).thenReturn(dummyResponse);

            BookingDto.BookingResponse resp = couponService.applyCoupon(userId, bookingId, "STUDENT20");

            assertThat(resp).isNotNull();
            // Verify booking state
            assertThat(booking.getDiscountAmount()).isEqualByComparingTo(BigDecimal.valueOf(80.00)); // 20% of 400
            assertThat(booking.getTotalAmount()).isEqualByComparingTo(BigDecimal.valueOf(320.00));
            assertThat(booking.getCouponCode()).isEqualTo("STUDENT20");
        }

        @Test
        @DisplayName("EP - Valid code: calculates flat discount correctly")
        void applyCoupon_validFlatDiscount_success() {
            Coupon coupon = Coupon.builder()
                    .code("FLAT100")
                    .discountType(Coupon.DiscountType.FLAT)
                    .discountValue(BigDecimal.valueOf(100.00))
                    .minOrderAmount(BigDecimal.valueOf(200.00))
                    .maxUsesPerUser(1)
                    .active(true)
                    .build();

            when(bookingRepository.findByIdAndUserId(bookingId, userId)).thenReturn(Optional.of(booking));
            when(couponRepository.findByCodeIgnoreCase("FLAT100")).thenReturn(Optional.of(coupon));
            when(couponUsageRepository.countByCouponAndUser(coupon, user)).thenReturn(0L);
            when(bookingRepository.save(any(Booking.class))).thenAnswer(i -> i.getArgument(0));

            couponService.applyCoupon(userId, bookingId, "flat100"); // case-insensitive

            assertThat(booking.getDiscountAmount()).isEqualByComparingTo(BigDecimal.valueOf(100.00));
            assertThat(booking.getTotalAmount()).isEqualByComparingTo(BigDecimal.valueOf(300.00));
            assertThat(booking.getCouponCode()).isEqualTo("FLAT100");
        }

        @Test
        @DisplayName("EP - Invalid non-existent code: throws 400 Bad Request")
        void applyCoupon_nonExistentCode_throwsException() {
            when(bookingRepository.findByIdAndUserId(bookingId, userId)).thenReturn(Optional.of(booking));
            when(couponRepository.findByCodeIgnoreCase("UNKNOWN99")).thenReturn(Optional.ofNullable(null));

            assertThatThrownBy(() -> couponService.applyCoupon(userId, bookingId, "UNKNOWN99"))
                    .isInstanceOf(BookingException.class)
                    .hasMessageContaining("Invalid coupon code: UNKNOWN99");
        }

        @Test
        @DisplayName("EP - Inactive code: throws 400 Bad Request")
        void applyCoupon_inactiveCode_throwsException() {
            Coupon coupon = Coupon.builder()
                    .code("DEACTIVATED")
                    .active(false)
                    .build();

            when(bookingRepository.findByIdAndUserId(bookingId, userId)).thenReturn(Optional.of(booking));
            when(couponRepository.findByCodeIgnoreCase("DEACTIVATED")).thenReturn(Optional.of(coupon));

            assertThatThrownBy(() -> couponService.applyCoupon(userId, bookingId, "DEACTIVATED"))
                    .isInstanceOf(BookingException.class)
                    .hasMessageContaining("is currently inactive");
        }
    }

    // =========================================================================
    // BOUNDARY VALUE ANALYSIS (BVA)
    // =========================================================================
    @Nested
    @DisplayName("Boundary Value Analysis (BVA): Capping, Minimum Order & Dates")
    class BoundaryValueAnalysisTests {

        @Test
        @DisplayName("BVA - Capping: discount exceeds cap, strictly capped at maxDiscountAmount")
        void applyCoupon_discountExceedsCap_cappedAtMax() {
            // 50% off capped at ₹150. For ₹500 order, 50% = ₹250 > ₹150 cap
            booking.setOriginalAmount(BigDecimal.valueOf(500.00));
            booking.setTotalAmount(BigDecimal.valueOf(500.00));

            Coupon coupon = Coupon.builder()
                    .code("FIRST50")
                    .discountType(Coupon.DiscountType.PERCENTAGE)
                    .discountValue(BigDecimal.valueOf(50.00))
                    .maxDiscountAmount(BigDecimal.valueOf(150.00))
                    .minOrderAmount(BigDecimal.valueOf(100.00))
                    .maxUsesPerUser(1)
                    .active(true)
                    .build();

            when(bookingRepository.findByIdAndUserId(bookingId, userId)).thenReturn(Optional.of(booking));
            when(couponRepository.findByCodeIgnoreCase("FIRST50")).thenReturn(Optional.of(coupon));
            when(couponUsageRepository.countByCouponAndUser(coupon, user)).thenReturn(0L);
            when(bookingRepository.save(any(Booking.class))).thenAnswer(i -> i.getArgument(0));

            couponService.applyCoupon(userId, bookingId, "FIRST50");

            // Assert discount is capped exactly at ₹150.00
            assertThat(booking.getDiscountAmount()).isEqualByComparingTo(BigDecimal.valueOf(150.00));
            assertThat(booking.getTotalAmount()).isEqualByComparingTo(BigDecimal.valueOf(350.00));
        }

        @Test
        @DisplayName("BVA - Capping: discount strictly below cap, exact percentage applied")
        void applyCoupon_discountBelowCap_exactDiscountApplied() {
            // 50% off capped at ₹150. For ₹200 order, 50% = ₹100 < ₹150 cap
            booking.setOriginalAmount(BigDecimal.valueOf(200.00));
            booking.setTotalAmount(BigDecimal.valueOf(200.00));

            Coupon coupon = Coupon.builder()
                    .code("FIRST50")
                    .discountType(Coupon.DiscountType.PERCENTAGE)
                    .discountValue(BigDecimal.valueOf(50.00))
                    .maxDiscountAmount(BigDecimal.valueOf(150.00))
                    .minOrderAmount(BigDecimal.valueOf(100.00))
                    .maxUsesPerUser(1)
                    .active(true)
                    .build();

            when(bookingRepository.findByIdAndUserId(bookingId, userId)).thenReturn(Optional.of(booking));
            when(couponRepository.findByCodeIgnoreCase("FIRST50")).thenReturn(Optional.of(coupon));
            when(couponUsageRepository.countByCouponAndUser(coupon, user)).thenReturn(0L);
            when(bookingRepository.save(any(Booking.class))).thenAnswer(i -> i.getArgument(0));

            couponService.applyCoupon(userId, bookingId, "FIRST50");

            assertThat(booking.getDiscountAmount()).isEqualByComparingTo(BigDecimal.valueOf(100.00));
            assertThat(booking.getTotalAmount()).isEqualByComparingTo(BigDecimal.valueOf(100.00));
        }

        @Test
        @DisplayName("BVA - Minimum Order: order amount ₹199.99 is just below boundary of ₹200.00 -> rejected")
        void applyCoupon_orderBelowMinimum_throwsException() {
            booking.setOriginalAmount(BigDecimal.valueOf(199.99));
            booking.setTotalAmount(BigDecimal.valueOf(199.99));

            Coupon coupon = Coupon.builder()
                    .code("FIRST50")
                    .minOrderAmount(BigDecimal.valueOf(200.00))
                    .active(true)
                    .build();

            when(bookingRepository.findByIdAndUserId(bookingId, userId)).thenReturn(Optional.of(booking));
            when(couponRepository.findByCodeIgnoreCase("FIRST50")).thenReturn(Optional.of(coupon));

            assertThatThrownBy(() -> couponService.applyCoupon(userId, bookingId, "FIRST50"))
                    .isInstanceOf(BookingException.class)
                    .hasMessageContaining("Minimum booking amount");
        }

        @Test
        @DisplayName("BVA - Minimum Order: order amount ₹200.00 is exactly on boundary -> accepted")
        void applyCoupon_orderExactlyOnMinimumBoundary_success() {
            booking.setOriginalAmount(BigDecimal.valueOf(200.00));
            booking.setTotalAmount(BigDecimal.valueOf(200.00));

            Coupon coupon = Coupon.builder()
                    .code("FIRST50")
                    .discountType(Coupon.DiscountType.PERCENTAGE)
                    .discountValue(BigDecimal.valueOf(50.00))
                    .maxDiscountAmount(BigDecimal.valueOf(150.00))
                    .minOrderAmount(BigDecimal.valueOf(200.00)) // Exact boundary
                    .maxUsesPerUser(1)
                    .active(true)
                    .build();

            when(bookingRepository.findByIdAndUserId(bookingId, userId)).thenReturn(Optional.of(booking));
            when(couponRepository.findByCodeIgnoreCase("FIRST50")).thenReturn(Optional.of(coupon));
            when(couponUsageRepository.countByCouponAndUser(coupon, user)).thenReturn(0L);
            when(bookingRepository.save(any(Booking.class))).thenAnswer(i -> i.getArgument(0));

            couponService.applyCoupon(userId, bookingId, "FIRST50");

            assertThat(booking.getDiscountAmount()).isEqualByComparingTo(BigDecimal.valueOf(100.00));
            assertThat(booking.getTotalAmount()).isEqualByComparingTo(BigDecimal.valueOf(100.00));
        }

        @Test
        @DisplayName("BVA - Expiration: validUntil in the past -> rejected")
        void applyCoupon_expiredCoupon_throwsException() {
            Coupon coupon = Coupon.builder()
                    .code("EXPIRED")
                    .validUntil(Instant.now().minus(1, ChronoUnit.HOURS)) // past
                    .active(true)
                    .build();

            when(bookingRepository.findByIdAndUserId(bookingId, userId)).thenReturn(Optional.of(booking));
            when(couponRepository.findByCodeIgnoreCase("EXPIRED")).thenReturn(Optional.of(coupon));

            assertThatThrownBy(() -> couponService.applyCoupon(userId, bookingId, "EXPIRED"))
                    .isInstanceOf(BookingException.class)
                    .hasMessageContaining("has expired");
        }

        @Test
        @DisplayName("BVA - Expiration: validFrom in the future -> rejected")
        void applyCoupon_futureCoupon_throwsException() {
            Coupon coupon = Coupon.builder()
                    .code("FUTURE")
                    .validFrom(Instant.now().plus(2, ChronoUnit.DAYS)) // future
                    .active(true)
                    .build();

            when(bookingRepository.findByIdAndUserId(bookingId, userId)).thenReturn(Optional.of(booking));
            when(couponRepository.findByCodeIgnoreCase("FUTURE")).thenReturn(Optional.of(coupon));

            assertThatThrownBy(() -> couponService.applyCoupon(userId, bookingId, "FUTURE"))
                    .isInstanceOf(BookingException.class)
                    .hasMessageContaining("is not valid yet");
        }
    }

    // =========================================================================
    // STATE & USAGE BOUNDARIES
    // =========================================================================
    @Nested
    @DisplayName("Single-Use and Lifecycle Boundaries")
    class UsageAndLifecycleTests {

        @Test
        @DisplayName("Boundary: Single-use limit per user exceeded -> rejected")
        void applyCoupon_userLimitExceeded_throwsException() {
            Coupon coupon = Coupon.builder()
                    .code("FIRST50")
                    .maxUsesPerUser(1)
                    .active(true)
                    .build();

            when(bookingRepository.findByIdAndUserId(bookingId, userId)).thenReturn(Optional.of(booking));
            when(couponRepository.findByCodeIgnoreCase("FIRST50")).thenReturn(Optional.of(coupon));
            // Simulate that user has already redeemed it once
            when(couponUsageRepository.countByCouponAndUser(coupon, user)).thenReturn(1L);

            assertThatThrownBy(() -> couponService.applyCoupon(userId, bookingId, "FIRST50"))
                    .isInstanceOf(BookingException.class)
                    .hasMessageContaining("already redeemed coupon FIRST50 the maximum allowed times");
        }

        @Test
        @DisplayName("Lifecycle: Removing applied coupon restores original amount")
        void removeCoupon_success() {
            booking.setOriginalAmount(BigDecimal.valueOf(400.00));
            booking.setTotalAmount(BigDecimal.valueOf(250.00));
            booking.setDiscountAmount(BigDecimal.valueOf(150.00));
            booking.setCouponCode("FIRST50");

            when(bookingRepository.findByIdAndUserId(bookingId, userId)).thenReturn(Optional.of(booking));
            when(bookingRepository.save(any(Booking.class))).thenAnswer(i -> i.getArgument(0));

            couponService.removeCoupon(userId, bookingId);

            assertThat(booking.getTotalAmount()).isEqualByComparingTo(BigDecimal.valueOf(400.00));
            assertThat(booking.getDiscountAmount()).isEqualByComparingTo(BigDecimal.ZERO);
            assertThat(booking.getCouponCode()).isNull();
        }
    }
}

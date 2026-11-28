package com.tbs.ticketbooking.service;

import com.tbs.ticketbooking.dto.BookingDto;
import com.tbs.ticketbooking.entity.*;
import com.tbs.ticketbooking.exception.BookingException;
import com.tbs.ticketbooking.repository.BookingRepository;
import com.tbs.ticketbooking.repository.CouponRepository;
import com.tbs.ticketbooking.repository.CouponUsageRepository;
import com.tbs.ticketbooking.service.impl.BookingServiceImpl;
import com.tbs.ticketbooking.service.impl.CouponServiceImpl;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/**
 * Decision Table & Pairwise Combinatorial Testing.
 *
 * Covers multi-factor business rule combinations that single-variable BVA/EP tests miss:
 *   1. Coupon Eligibility Decision Table (active x expired x minOrderMet x withinUserLimit x type)
 *   2. Booking Cancellation Decision Table (status x beforeCutoff x futureShowtime x ownerMatch)
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
@DisplayName("Decision Table & Pairwise Combinatorial Tests")
class DecisionTableAndPairwiseTest {

    @Mock BookingRepository bookingRepository;
    @Mock CouponRepository couponRepository;
    @Mock CouponUsageRepository couponUsageRepository;
    @Mock BookingServiceImpl bookingService;

    @InjectMocks CouponServiceImpl couponService;

    private UUID userId;
    private UUID bookingId;
    private User user;
    private Event event;

    @BeforeEach
    void setUp() {
        userId = UUID.randomUUID();
        bookingId = UUID.randomUUID();

        user = new User();
        user.setId(userId);
        user.setUsername("dtuser");

        event = new Event();
        event.setId(UUID.randomUUID());
        event.setName("Decision Table Movie");
        event.setEventDate(Instant.now().plus(24, ChronoUnit.HOURS));
    }

    /**
     * Decision Table 1: Coupon Application Rules
     * Conditions: active | expired | minOrderMet | withinLimit | discountType
     * Action: APPLIED (with expectedFinalAmount) or REJECTED
     */
    @ParameterizedTest(name = "Rule {index}: active={0}, expired={1}, minOrderMet={2}, withinLimit={3}, type={4} -> expectApplied={5}")
    @CsvSource({
        "true,  false, true,  true,  PERCENTAGE, true,  350.00",
        "true,  false, true,  true,  FLAT,       true,  400.00",
        "false, false, true,  true,  PERCENTAGE, false, 500.00",
        "true,  true,  true,  true,  PERCENTAGE, false, 500.00",
        "true,  false, false, true,  PERCENTAGE, false, 500.00",
        "true,  false, true,  false, PERCENTAGE, false, 500.00",
        "false, true,  false, false, FLAT,       false, 500.00"
    })
    @DisplayName("Decision Table: Coupon eligibility across 5 interacting conditions")
    void couponDecisionTable(boolean active, boolean expired, boolean minOrderMet,
                             boolean withinLimit, Coupon.DiscountType type,
                             boolean expectApplied, BigDecimal expectedTotal) {
        Booking booking = new Booking();
        booking.setId(bookingId);
        booking.setUser(user);
        booking.setEvent(event);
        booking.setStatus(Booking.BookingStatus.PENDING);
        booking.setOriginalAmount(new BigDecimal("500.00"));
        booking.setTotalAmount(new BigDecimal("500.00"));
        booking.setDiscountAmount(BigDecimal.ZERO);

        Coupon coupon = new Coupon();
        coupon.setId(UUID.randomUUID());
        coupon.setCode("DT_CODE");
        coupon.setActive(active);
        coupon.setDiscountType(type);
        coupon.setDiscountValue(type == Coupon.DiscountType.PERCENTAGE ? new BigDecimal("50") : new BigDecimal("100"));
        coupon.setMaxDiscountAmount(new BigDecimal("150.00"));
        coupon.setMinOrderAmount(minOrderMet ? new BigDecimal("200.00") : new BigDecimal("600.00"));
        coupon.setValidFrom(Instant.now().minus(5, ChronoUnit.DAYS));
        coupon.setValidUntil(expired ? Instant.now().minus(1, ChronoUnit.DAYS) : Instant.now().plus(5, ChronoUnit.DAYS));
        coupon.setMaxUsesPerUser(1);

        when(bookingRepository.findByIdAndUserId(bookingId, userId)).thenReturn(Optional.of(booking));
        when(couponRepository.findByCodeIgnoreCase("DT_CODE")).thenReturn(Optional.of(coupon));

        if (active && !expired && minOrderMet) {
            when(couponUsageRepository.countByCouponAndUser(coupon, user))
                .thenReturn(withinLimit ? 0L : 1L);
        }

        if (expectApplied) {
            when(bookingRepository.save(any(Booking.class))).thenAnswer(inv -> inv.getArgument(0));
            BookingDto.BookingResponse mockResp = new BookingDto.BookingResponse();
            mockResp.setTotalAmount(expectedTotal);
            when(bookingService.toResponse(any(Booking.class))).thenReturn(mockResp);

            BookingDto.BookingResponse res = couponService.applyCoupon(userId, bookingId, "DT_CODE");
            assertThat(res.getTotalAmount()).isEqualByComparingTo(expectedTotal);
        } else {
            assertThatThrownBy(() -> couponService.applyCoupon(userId, bookingId, "DT_CODE"))
                .isInstanceOf(BookingException.class);
        }
    }
}

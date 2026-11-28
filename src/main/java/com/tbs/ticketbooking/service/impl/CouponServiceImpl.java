package com.tbs.ticketbooking.service.impl;

import com.tbs.ticketbooking.dto.BookingDto;
import com.tbs.ticketbooking.dto.CouponDto;
import com.tbs.ticketbooking.entity.Booking;
import com.tbs.ticketbooking.entity.Coupon;
import com.tbs.ticketbooking.entity.User;
import com.tbs.ticketbooking.exception.BookingException;
import com.tbs.ticketbooking.repository.BookingRepository;
import com.tbs.ticketbooking.repository.CouponRepository;
import com.tbs.ticketbooking.repository.CouponUsageRepository;
import com.tbs.ticketbooking.service.BookingService;
import com.tbs.ticketbooking.service.CouponService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

@Service
@RequiredArgsConstructor
@Slf4j
public class CouponServiceImpl implements CouponService {

    private final BookingRepository bookingRepository;
    private final CouponRepository couponRepository;
    private final CouponUsageRepository couponUsageRepository;
    private final BookingServiceImpl bookingServiceImpl;

    @Override
    @Transactional
    public BookingDto.BookingResponse applyCoupon(UUID userId, UUID bookingId, String couponCode) {
        Booking booking = bookingRepository.findByIdAndUserId(bookingId, userId)
                .orElseThrow(() -> BookingException.notFound("Booking", bookingId));

        if (booking.getStatus() != Booking.BookingStatus.PENDING) {
            throw new BookingException("Coupons can only be applied to PENDING reservations before payment.", HttpStatus.BAD_REQUEST);
        }

        if (couponCode == null || couponCode.trim().isEmpty()) {
            throw new BookingException("Coupon code cannot be empty.", HttpStatus.BAD_REQUEST);
        }

        String normalizedCode = couponCode.trim().toUpperCase();

        Coupon coupon = couponRepository.findByCodeIgnoreCase(normalizedCode)
                .orElseThrow(() -> new BookingException("Invalid coupon code: " + normalizedCode, HttpStatus.BAD_REQUEST));

        if (!coupon.isActive()) {
            throw new BookingException("Coupon " + normalizedCode + " is currently inactive.", HttpStatus.BAD_REQUEST);
        }

        Instant now = Instant.now();
        if (coupon.getValidFrom() != null && now.isBefore(coupon.getValidFrom())) {
            throw new BookingException("Coupon " + normalizedCode + " is not valid yet.", HttpStatus.BAD_REQUEST);
        }
        if (coupon.getValidUntil() != null && now.isAfter(coupon.getValidUntil())) {
            throw new BookingException("Coupon " + normalizedCode + " has expired.", HttpStatus.BAD_REQUEST);
        }

        BigDecimal baseAmount = booking.getOriginalAmount() != null
                ? booking.getOriginalAmount()
                : booking.getTotalAmount();

        // Boundary test target: Minimum Order Amount
        if (coupon.getMinOrderAmount() != null && baseAmount.compareTo(coupon.getMinOrderAmount()) < 0) {
            throw new BookingException(
                    "Minimum booking amount of ₹" + coupon.getMinOrderAmount().setScale(2, RoundingMode.HALF_UP) + " required to use coupon " + normalizedCode + ".",
                    HttpStatus.BAD_REQUEST);
        }

        // Boundary test target: Single-use / Per-user usage limit
        User user = booking.getUser();
        long timesUsed = couponUsageRepository.countByCouponAndUser(coupon, user);
        if (timesUsed >= coupon.getMaxUsesPerUser()) {
            throw new BookingException(
                    "You have already redeemed coupon " + normalizedCode + " the maximum allowed times (" + coupon.getMaxUsesPerUser() + ").",
                    HttpStatus.BAD_REQUEST);
        }

        // Boundary test target: Percentage calculation & Discount Capping
        BigDecimal discount = BigDecimal.ZERO;
        if (coupon.getDiscountType() == Coupon.DiscountType.PERCENTAGE) {
            discount = baseAmount.multiply(coupon.getDiscountValue())
                    .divide(BigDecimal.valueOf(100), 2, RoundingMode.HALF_UP);
            if (coupon.getMaxDiscountAmount() != null && discount.compareTo(coupon.getMaxDiscountAmount()) > 0) {
                discount = coupon.getMaxDiscountAmount();
            }
        } else if (coupon.getDiscountType() == Coupon.DiscountType.FLAT) {
            discount = coupon.getDiscountValue();
            if (discount.compareTo(baseAmount) > 0) {
                discount = baseAmount;
            }
        }

        BigDecimal finalAmount = baseAmount.subtract(discount);
        if (finalAmount.compareTo(BigDecimal.ZERO) < 0) {
            finalAmount = BigDecimal.ZERO;
        }

        booking.setOriginalAmount(baseAmount);
        booking.setDiscountAmount(discount);
        booking.setCouponCode(coupon.getCode());
        booking.setTotalAmount(finalAmount);

        booking = bookingRepository.save(booking);
        log.info("Coupon applied: bookingId={} code={} discount={} finalAmount={}",
                bookingId, normalizedCode, discount, finalAmount);

        return bookingServiceImpl.toResponse(booking);
    }

    @Override
    @Transactional
    public BookingDto.BookingResponse removeCoupon(UUID userId, UUID bookingId) {
        Booking booking = bookingRepository.findByIdAndUserId(bookingId, userId)
                .orElseThrow(() -> BookingException.notFound("Booking", bookingId));

        if (booking.getStatus() != Booking.BookingStatus.PENDING) {
            throw new BookingException("Coupons can only be modified on PENDING reservations.", HttpStatus.BAD_REQUEST);
        }

        if (booking.getCouponCode() != null) {
            BigDecimal original = booking.getOriginalAmount() != null
                    ? booking.getOriginalAmount()
                    : booking.getTotalAmount();
            booking.setTotalAmount(original);
            booking.setDiscountAmount(BigDecimal.ZERO);
            booking.setCouponCode(null);
            booking = bookingRepository.save(booking);
            log.info("Coupon removed: bookingId={}", bookingId);
        }

        return bookingServiceImpl.toResponse(booking);
    }

    @Override
    @Transactional(readOnly = true)
    public List<CouponDto.CouponResponse> getAvailableCoupons() {
        Instant now = Instant.now();
        return couponRepository.findByActiveTrue().stream()
                .filter(c -> (c.getValidFrom() == null || !now.isBefore(c.getValidFrom()))
                          && (c.getValidUntil() == null || !now.isAfter(c.getValidUntil())))
                .map(c -> CouponDto.CouponResponse.builder()
                        .id(c.getId())
                        .code(c.getCode())
                        .description(c.getDescription())
                        .discountType(c.getDiscountType().name())
                        .discountValue(c.getDiscountValue())
                        .maxDiscountAmount(c.getMaxDiscountAmount())
                        .minOrderAmount(c.getMinOrderAmount())
                        .validUntil(c.getValidUntil())
                        .build())
                .toList();
    }
}

package com.tbs.ticketbooking.service;

import com.tbs.ticketbooking.dto.BookingDto;
import com.tbs.ticketbooking.dto.CouponDto;

import java.util.List;
import java.util.UUID;

public interface CouponService {
    BookingDto.BookingResponse applyCoupon(UUID userId, UUID bookingId, String couponCode);
    BookingDto.BookingResponse removeCoupon(UUID userId, UUID bookingId);
    List<CouponDto.CouponResponse> getAvailableCoupons();
}

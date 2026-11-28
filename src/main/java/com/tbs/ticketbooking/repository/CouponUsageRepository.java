package com.tbs.ticketbooking.repository;

import com.tbs.ticketbooking.entity.Coupon;
import com.tbs.ticketbooking.entity.CouponUsage;
import com.tbs.ticketbooking.entity.User;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.UUID;

@Repository
public interface CouponUsageRepository extends JpaRepository<CouponUsage, UUID> {
    long countByCouponAndUser(Coupon coupon, User user);
    void deleteByBookingId(UUID bookingId);
}

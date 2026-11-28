package com.tbs.ticketbooking.controller;

import com.tbs.ticketbooking.dto.CouponDto;
import com.tbs.ticketbooking.service.CouponService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/coupons")
@RequiredArgsConstructor
public class CouponController {

    private final CouponService couponService;

    @GetMapping
    public ResponseEntity<List<CouponDto.CouponResponse>> getAvailableCoupons() {
        return ResponseEntity.ok(couponService.getAvailableCoupons());
    }
}

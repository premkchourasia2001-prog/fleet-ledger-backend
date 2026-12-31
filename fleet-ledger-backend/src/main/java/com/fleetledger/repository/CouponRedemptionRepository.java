package com.fleetledger.repository;

import com.fleetledger.model.CouponRedemption;
import org.springframework.data.jpa.repository.JpaRepository;

public interface CouponRedemptionRepository extends JpaRepository<CouponRedemption, Long> {
    boolean existsByCouponIdAndOwnerId(Long couponId, Long ownerId);
    boolean existsByCouponCodeIgnoreCaseAndOwnerId(String couponCode, Long ownerId);
}
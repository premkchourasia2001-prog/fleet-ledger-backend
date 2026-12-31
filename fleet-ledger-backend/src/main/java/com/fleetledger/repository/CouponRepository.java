package com.fleetledger.repository;

import com.fleetledger.model.Coupon;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface CouponRepository extends JpaRepository<Coupon, Long> {

    Optional<Coupon> findByCodeIgnoreCase(String code);

    @Query("""
            SELECT c FROM Coupon c
             WHERE c.active = true
               AND c.usedCount < c.maxTotalUses
             ORDER BY c.id DESC
            """)
    List<Coupon> findAllUsableCoupons();

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
            UPDATE Coupon c
               SET c.usedCount = c.usedCount + 1,
                   c.active = CASE WHEN (c.usedCount + 1) >= c.maxTotalUses THEN false ELSE c.active END
             WHERE UPPER(c.code) = UPPER(:code)
               AND c.active = true
               AND c.usedCount < c.maxTotalUses
            """)
    int consumeCouponAtomically(@Param("code") String code);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("DELETE FROM Coupon c WHERE c.usedCount >= c.maxTotalUses")
    int deleteExhaustedCoupons();
}
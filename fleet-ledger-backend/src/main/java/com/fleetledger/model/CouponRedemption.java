package com.fleetledger.model;

import jakarta.persistence.*;
import lombok.*;

import java.time.Instant;

@Entity
@Table(
        name = "coupon_redemptions",
        uniqueConstraints = @UniqueConstraint(
                name = "uq_coupon_redemption_owner",
                columnNames = {"coupon_id", "owner_id"}
        )
)
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class CouponRedemption {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "coupon_id", nullable = false)
    private Long couponId;

    @Column(name = "coupon_code", nullable = false, length = 64)
    private String couponCode;

    @Column(name = "owner_id", nullable = false)
    private Long ownerId;

    @Column(name = "order_id", nullable = false, length = 120)
    private String orderId;

    @Column(name = "redeemed_at", nullable = false)
    private Instant redeemedAt;
}
package com.fleetledger.model;

import jakarta.persistence.*;
import lombok.*;

import java.math.BigDecimal;
import java.time.Instant;

@Entity
@Table(name = "subscription_plans")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class SubscriptionPlan {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, unique = true, length = 40)
    private String planCode;

    @Column(nullable = false, length = 80)
    private String displayName;

    @Column(length = 400)
    private String description;

    @Column(nullable = false)
    private Integer maxVehicles; // -1 for unlimited

    @Column(nullable = false, precision = 10, scale = 2)
    private BigDecimal monthlyPriceInr;

    @Column(nullable = false, precision = 10, scale = 2)
    private BigDecimal annualPriceInr;

    @Column(nullable = false)
    private Integer trialDays;

    @Column(length = 100)
    private String gatewayMonthlyPlanId;

    @Column(length = 100)
    private String gatewayAnnualPlanId;

    @Column(nullable = false)
    @Builder.Default
    private boolean active = true;

    @Column(nullable = false)
    @Builder.Default
    private boolean publicPlan = true;

    @Column(nullable = false)
    @Builder.Default
    private Integer sortOrder = 1;

    @Column(nullable = false)
    @Builder.Default
    private Instant updatedAt = Instant.now();

    private Long updatedBySuperAdminId;
}

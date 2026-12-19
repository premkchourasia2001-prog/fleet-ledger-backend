package com.fleetledger.model;

import jakarta.persistence.*;
import lombok.*;

import java.math.BigDecimal;
import java.time.Instant;

@Entity
@Table(name = "owner_subscriptions")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class OwnerSubscription {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, unique = true)
    private Long ownerId;

    @ManyToOne(fetch = FetchType.EAGER, optional = false)
    @JoinColumn(name = "plan_id")
    private SubscriptionPlan plan;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 30)
    private SubscriptionStatus status;

    @Column(nullable = false, length = 20)
    @Builder.Default
    private String billingCycle = "MONTHLY"; // MONTHLY, ANNUAL, TRIAL, MANUAL_GRANT

    @Column(nullable = false, precision = 10, scale = 2)
    @Builder.Default
    private BigDecimal lockedPriceInr = BigDecimal.ZERO;

    @Column(nullable = false)
    private Instant startedAt;

    @Column(nullable = false)
    private Instant validUntil;

    private Instant graceUntil;

    @Column(length = 120)
    private String gatewaySubscriptionId;

    @Column(length = 120)
    private String lastPaymentReference;

    @Column(length = 300)
    private String adminNote;

    @Column(nullable = false)
    @Builder.Default
    private Instant updatedAt = Instant.now();
}

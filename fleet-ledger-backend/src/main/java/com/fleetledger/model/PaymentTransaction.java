package com.fleetledger.model;

import jakarta.persistence.*;
import lombok.*;

import java.math.BigDecimal;
import java.time.Instant;

@Entity
@Table(name = "payment_transactions")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class PaymentTransaction {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private Long ownerId;

    @Column(nullable = false)
    private Long planId;

    @Column(nullable = false, length = 20)
    private String billingCycle;

    @Column(length = 40)
    private String couponCode;

     @Column(name = "public_id", unique = true, nullable = false, updatable = false, length = 32)
    private String publicId;

    @PrePersist
    protected void assignPublicId() {
    if (this.publicId == null || this.publicId.isBlank()) {
        this.publicId = com.fleetledger.util.PublicIdGenerator.generate("PAY"); // change prefix per entity
    }
    }


    @Column(nullable = false, precision = 10, scale = 2)
    private BigDecimal amountInr;

    @Column(unique = true, length = 120)
    private String gatewayOrderId;

    @Column(unique = true, length = 120)
    private String gatewayPaymentId;

    @Column(nullable = false, length = 20)
    @Builder.Default
    private String status = "PENDING"; // PENDING, CAPTURED, FAILED

    @Column(nullable = false)
    @Builder.Default
    private Instant createdAt = Instant.now();

    private Instant updatedAt;
}

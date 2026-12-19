package com.fleetledger.model;

import jakarta.persistence.*;
import lombok.*;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;

@Entity
@Table(name = "vehicles")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class Vehicle {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private Long ownerId;

    @Column(nullable = false, unique = true, length = 30)
    private String registrationNumber;

    @Column(length = 80)
    private String model;

    @Column(precision = 6, scale = 2)
    @Builder.Default
    private BigDecimal expectedMileageKmpl = BigDecimal.valueOf(4.5);

    @Column(precision = 8, scale = 2)
    private BigDecimal tankCapacityLiters;

    @Column(nullable = false, precision = 12, scale = 2)
    @Builder.Default
    private BigDecimal fastagBalance = BigDecimal.ZERO;

    @Column(length = 300)
    private String photoUrl;

    @Column(length = 20)
    @Builder.Default
    private String preferredLanguage = "ENGLISH";

    @Column(nullable = false, length = 20)
    @Builder.Default
    private String status = "NOT_ASSIGNED"; // LIVE, NOT_ASSIGNED

    private LocalDate insuranceExpiryDate;
    private LocalDate permitExpiryDate;
    private LocalDate pucExpiryDate;

    @Column(nullable = false)
    @Builder.Default
    private Instant createdAt = Instant.now();
}

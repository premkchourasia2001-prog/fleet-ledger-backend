package com.fleetledger.model;

import jakarta.persistence.*;
import lombok.*;

import java.math.BigDecimal;
import java.time.Instant;

@Entity
@Table(name = "trips")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class Trip {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private Long ownerId;

    @Column(nullable = false)
    private Long vehicleId;

    @Column(nullable = false)
    private Long driverId;

    @Column(nullable = false, length = 120)
    private String origin;

    @Column(nullable = false, length = 120)
    private String destination;

    @Column(length = 120)
    private String partyName;

    @Column(nullable = false, precision = 12, scale = 2)
    @Builder.Default
    private BigDecimal freightAmount = BigDecimal.ZERO;

    @Column(nullable = false, precision = 12, scale = 2)
    @Builder.Default
    private BigDecimal advanceGiven = BigDecimal.ZERO;

    private Long startOdometer;
    private Long endOdometer;

    private Double lastLatitude;
    private Double lastLongitude;

    @Column(nullable = false, length = 20)
    @Builder.Default
    private String status = "LIVE"; // LIVE, COMPLETED

    @Column(nullable = false)
    @Builder.Default
    private boolean fuelTheftAlert = false;

    @Column(nullable = false)
    @Builder.Default
    private Instant startedAt = Instant.now();

    private Instant completedAt;
}

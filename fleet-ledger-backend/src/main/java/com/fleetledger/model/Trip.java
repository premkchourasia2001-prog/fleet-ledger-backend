package com.fleetledger.model;

import com.fleetledger.util.PublicIdGenerator;
import jakarta.persistence.*;
import lombok.*;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Locale;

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

    @Column(name = "owner_id", nullable = false)
    private Long ownerId;

    @Column(name = "public_id", unique = true, nullable = false, updatable = false, length = 32)
    private String publicId;

    @Column(name = "vehicle_id", nullable = false)
    private Long vehicleId;

    @Column(name = "driver_id", nullable = false)
    private Long driverId;

    @Column(name = "origin", nullable = false, length = 120)
    private String origin;

    @Column(name = "destination", nullable = false, length = 120)
    private String destination;

    @Column(name = "party_name", length = 120)
    private String partyName;

    @Column(name = "freight_amount", nullable = false, precision = 12, scale = 2)
    @Builder.Default
    private BigDecimal freightAmount = BigDecimal.ZERO;

    @Column(name = "advance_given", nullable = false, precision = 12, scale = 2)
    @Builder.Default
    private BigDecimal advanceGiven = BigDecimal.ZERO;

    @Column(name = "start_odometer")
    private Long startOdometer;

    @Column(name = "end_odometer")
    private Long endOdometer;

    @Column(name = "last_latitude")
    private Double lastLatitude;

    @Column(name = "last_longitude")
    private Double lastLongitude;

    @Column(name = "status", nullable = false, length = 20)
    @Builder.Default
    private String status = "LIVE";

    @Column(name = "fuel_theft_alert", nullable = false)
    @Builder.Default
    private boolean fuelTheftAlert = false;

    @Column(name = "started_at", nullable = false)
    private Instant startedAt;

    @Column(name = "completed_at")
    private Instant completedAt;

    @PrePersist
    protected void onCreate() {
        if (this.publicId == null || this.publicId.isBlank()) {
            this.publicId = PublicIdGenerator.generate("TRP");
        }
        if (this.status == null || this.status.isBlank()) {
            this.status = "LIVE";
        } else {
            this.status = this.status.trim().toUpperCase(Locale.ROOT);
        }
        if (this.freightAmount == null) {
            this.freightAmount = BigDecimal.ZERO;
        }
        if (this.advanceGiven == null) {
            this.advanceGiven = BigDecimal.ZERO;
        }
        if (this.startedAt == null) {
            this.startedAt = Instant.now();
        }
    }
}
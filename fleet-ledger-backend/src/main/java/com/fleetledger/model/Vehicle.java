package com.fleetledger.model;

import com.fasterxml.jackson.annotation.JsonAlias;
import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fleetledger.util.PublicIdGenerator;
import jakarta.persistence.*;
import lombok.*;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;

@Entity
@Table(
        name = "vehicles",
        indexes = {
                @Index(name = "idx_vehicles_owner_id", columnList = "owner_id"),
                @Index(name = "idx_vehicles_last_recorded_at", columnList = "last_recorded_at")
        }
)
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class Vehicle {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "owner_id", nullable = false)
    private Long ownerId;

    @JsonAlias({"vehicleNumber", "vehicle_number", "registration_number"})
    @Column(name = "registration_number", nullable = false, unique = true, length = 30)
    private String registrationNumber;

    @Column(name = "model", length = 80)
    private String model;

    @Column(name = "expected_mileage_kmpl", precision = 6, scale = 2)
    @Builder.Default
    private BigDecimal expectedMileageKmpl = BigDecimal.valueOf(4.5);

    @Column(name = "tank_capacity_liters", precision = 8, scale = 2)
    private BigDecimal tankCapacityLiters;

    @Column(name = "fastag_balance", nullable = false, precision = 12, scale = 2)
    @Builder.Default
    private BigDecimal fastagBalance = BigDecimal.ZERO;

    @Column(name = "photo_url", length = 300)
    private String photoUrl;

    @Column(name = "preferred_language", length = 20)
    @Builder.Default
    private String preferredLanguage = "ENGLISH";

    @Column(name = "status", nullable = false, length = 20)
    @Builder.Default
    private String status = "NOT_ASSIGNED"; // LIVE, NOT_ASSIGNED

    @Column(name = "insurance_expiry_date")
    private LocalDate insuranceExpiryDate;

    @Column(name = "permit_expiry_date")
    private LocalDate permitExpiryDate;

    @Column(name = "puc_expiry_date")
    private LocalDate pucExpiryDate;

    // Latest-state location snapshot (overwritten only on strictly newer recordedAt)
    @Column(name = "last_lat")
    private Double lastLat;

    @Column(name = "last_lng")
    private Double lastLng;

    @Column(name = "last_accuracy_meters")
    private Double lastAccuracyMeters;

    @Column(name = "last_speed_kmh")
    private Double lastSpeedKmh;

    @Column(name = "last_heading")
    private Double lastHeading;

    @Column(name = "public_id", unique = true, nullable = false, updatable = false, length = 32)
    private String publicId;

    @Column(name = "last_location_source", length = 20)
    private String lastLocationSource;

    @Column(name = "last_recorded_at")
    private Instant lastRecordedAt;

    @Column(name = "created_at", nullable = false, updatable = false)
    @Builder.Default
    private Instant createdAt = Instant.now();

    @PrePersist
    protected void onCreate() {
        if (this.registrationNumber != null) {
            this.registrationNumber = this.registrationNumber.trim().toUpperCase();
        }
        if (this.publicId == null || this.publicId.isBlank()) {
            this.publicId = PublicIdGenerator.generate("VEH");
        }
        if (this.expectedMileageKmpl == null) {
            this.expectedMileageKmpl = BigDecimal.valueOf(4.5);
        }
        if (this.fastagBalance == null) {
            this.fastagBalance = BigDecimal.ZERO;
        }
        if (this.preferredLanguage == null || this.preferredLanguage.isBlank()) {
            this.preferredLanguage = "ENGLISH";
        }
        if (this.status == null || this.status.isBlank()) {
            this.status = "NOT_ASSIGNED";
        }
        if (this.createdAt == null) {
            this.createdAt = Instant.now();
        }
    }

    @Transient
    @JsonIgnore
    public String getVehicleNumber() {
        return this.registrationNumber;
    }

    public void setVehicleNumber(String vehicleNumber) {
        this.registrationNumber = vehicleNumber;
    }
}
package com.fleetledger.model;

import jakarta.persistence.*;
import lombok.*;

import java.math.BigDecimal;
import java.time.Instant;

@Entity
@Table(name = "expenses")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class Expense {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private Long ownerId;

    private Long tripId;
    private Long vehicleId;
    private Long driverId;

    @Column(nullable = false, length = 40)
    private String category; // FUEL_BILL, TOLL_RECEIPT, MAINTENANCE_BILL, PARKING_RECEIPT, GENERAL_EXPENSE

    @Column(nullable = false, length = 30)
    @Builder.Default
    private String paymentMode = "DRIVER_CASH"; // DRIVER_CASH, FASTAG_WALLET, OWNER_DIRECT

    @Column(nullable = false, precision = 12, scale = 2)
    private BigDecimal amount;

    @Column(precision = 8, scale = 2)
    private BigDecimal liters;

    private Long odometerReading;
    private Double latitude;
    private Double longitude;

    @Column(length = 300)
    private String receiptImageUrl;

    @Column(length = 500)
    private String notes;

    @Column(nullable = false)
    @Builder.Default
    private boolean flaggedForReview = false;

    @Column(nullable = false)
    @Builder.Default
    private Instant createdAt = Instant.now();
}

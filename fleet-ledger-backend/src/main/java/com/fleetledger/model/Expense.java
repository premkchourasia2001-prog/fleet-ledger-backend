package com.fleetledger.model;

import com.fleetledger.util.PublicIdGenerator;
import jakarta.persistence.*;
import lombok.*;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;

@Entity
@Table(
        name = "expenses",
        indexes = {
                @Index(name = "idx_expenses_owner_sha", columnList = "owner_id,receipt_sha256"),
                @Index(name = "idx_expenses_owner_txn", columnList = "owner_id,transaction_id"),
                @Index(name = "idx_expenses_scan_id", columnList = "scan_id")
        }
)
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class Expense {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "owner_id", nullable = false)
    private Long ownerId;

    @Column(name = "trip_id")
    private Long tripId;

    @Column(name = "vehicle_id")
    private Long vehicleId;

    @Column(name = "driver_id")
    private Long driverId;

    @Column(name = "scan_id", length = 64)
    private String scanId;

    @Column(name = "receipt_sha256", length = 64)
    private String receiptSha256;

    @Column(name = "transaction_id", length = 128)
    private String transactionId;

    @Column(name = "vehicle_number", length = 32)
    private String vehicleNumber;

    @Column(name = "expense_date")
    private LocalDate expenseDate;

    @Column(name = "category", nullable = false, length = 40)
    private String category; // FUEL_BILL, TOLL_RECEIPT, MAINTENANCE_BILL, PARKING_RECEIPT, GENERAL_EXPENSE

    @Column(name = "payment_mode", nullable = false, length = 30)
    @Builder.Default
    private String paymentMode = "DRIVER_CASH"; // DRIVER_CASH, FASTAG_WALLET, OWNER_DIRECT

    @Column(name = "amount", nullable = false, precision = 12, scale = 2)
    private BigDecimal amount;

    @Column(name = "ocr_amount_snapshot", precision = 12, scale = 2)
    private BigDecimal ocrAmountSnapshot;

    @Column(name = "liters", precision = 8, scale = 2)
    private BigDecimal liters;

    @Column(name = "odometer_reading")
    private Long odometerReading;

    @Column(name = "latitude")
    private Double latitude;

    @Column(name = "longitude")
    private Double longitude;

    @Column(name = "receipt_image_url", length = 512)
    private String receiptImageUrl;

    @Column(name = "notes", length = 500)
    private String notes;

    @Column(name = "verification_status", nullable = false, length = 32)
    @Builder.Default
    private String verificationStatus = "AUTO_VERIFIED"; // AUTO_VERIFIED, PENDING_OWNER_APPROVAL, REJECTED

    @Column(name = "fraud_flags", length = 512)
    private String fraudFlags;

    @Column(name = "edited_by_driver", nullable = false)
    @Builder.Default
    private boolean editedByDriver = false;

    @Column(name = "flagged_for_review", nullable = false)
    @Builder.Default
    private boolean flaggedForReview = false;

    @Column(name = "public_id", unique = true, nullable = false, updatable = false, length = 32)
    private String publicId;

    @Column(name = "created_at", nullable = false, updatable = false)
    @Builder.Default
    private Instant createdAt = Instant.now();

    @PrePersist
    protected void onCreate() {
        if (this.publicId == null || this.publicId.isBlank()) {
            this.publicId = PublicIdGenerator.generate("EXP");
        }
        if (this.paymentMode == null || this.paymentMode.isBlank()) {
            this.paymentMode = "DRIVER_CASH";
        }
        if (this.verificationStatus == null || this.verificationStatus.isBlank()) {
            this.verificationStatus = "AUTO_VERIFIED";
        }
        if (this.createdAt == null) {
            this.createdAt = Instant.now();
        }
    }
}
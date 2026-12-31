package com.fleetledger.model;

import com.fleetledger.util.PublicIdGenerator;
import jakarta.persistence.*;
import lombok.*;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;

@Entity
@Table(
        name = "receipt_scans",
        indexes = {
                @Index(name = "idx_receipt_scans_owner_sha", columnList = "owner_id,receipt_sha256"),
                @Index(name = "idx_receipt_scans_driver_created", columnList = "driver_id,created_at"),
                @Index(name = "idx_receipt_scans_public_id", columnList = "public_id")
        }
)
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class ReceiptScan {

    @Id
    @Column(name = "scan_id", length = 64, nullable = false, updatable = false)
    private String scanId;

    @Column(name = "owner_id", nullable = false)
    private Long ownerId;

    @Column(name = "driver_id", nullable = false)
    private Long driverId;

    @Column(name = "trip_id")
    private Long tripId;

    @Column(name = "receipt_image_url", length = 512, nullable = false)
    private String receiptImageUrl;

    @Column(name = "receipt_sha256", length = 64, nullable = false)
    private String receiptSha256;

    @Column(name = "language_used", length = 32)
    private String languageUsed;

    @Column(name = "ocr_extracted_amount", precision = 12, scale = 2)
    private BigDecimal ocrExtractedAmount;

    @Column(name = "ocr_fare_amount", precision = 12, scale = 2)
    private BigDecimal ocrFareAmount;

    @Column(name = "ocr_penalty_amount", precision = 12, scale = 2)
    private BigDecimal ocrPenaltyAmount;

    @Column(name = "ocr_transaction_id", length = 128)
    private String ocrTransactionId;

    @Column(name = "ocr_vehicle_number", length = 32)
    private String ocrVehicleNumber;

    @Column(name = "ocr_date")
    private LocalDate ocrDate;

    @Column(name = "ocr_time", length = 32)
    private String ocrTime;

    @Column(name = "ocr_detected_category", length = 64)
    private String ocrDetectedCategory;

    @Column(name = "ocr_confidence", length = 16)
    private String ocrConfidence;

    @Column(name = "needs_manual_review", nullable = false)
    private boolean needsManualReview;

    @Column(name = "allowed_driver_ceiling", precision = 12, scale = 2)
    private BigDecimal allowedDriverCeiling;

    @Column(name = "payload_signature", length = 128)
    private String payloadSignature;

    @Column(name = "ocr_raw_text", columnDefinition = "TEXT")
    private String ocrRawText;

    @Column(name = "status", length = 32, nullable = false)
    private String status; // DRAFT_REVIEW | CONFIRMED | REJECTED

    @Column(name = "expense_id")
    private Long expenseId;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "public_id", unique = true, nullable = false, updatable = false, length = 32)
    private String publicId;

    @PrePersist
    protected void onCreate() {
        if (this.publicId == null || this.publicId.isBlank()) {
            this.publicId = PublicIdGenerator.generate("SCN");
        }
        if (this.createdAt == null) {
            this.createdAt = Instant.now();
        }
        if (this.status == null || this.status.isBlank()) {
            this.status = "DRAFT_REVIEW";
        }
    }
}
package com.fleetledger.service;

import com.fleetledger.model.ReceiptScan;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

@Service
public class ExpenseVerificationService {

    private final BigDecimal maxMarkupPct;
    private final BigDecimal maxMarkupAbs;

    public ExpenseVerificationService(
            @Value("${app.expense.max-driver-markup-pct:0.05}") BigDecimal maxMarkupPct,
            @Value("${app.expense.max-driver-markup-abs:25}") BigDecimal maxMarkupAbs
    ) {
        this.maxMarkupPct = maxMarkupPct;
        this.maxMarkupAbs = maxMarkupAbs;
    }

    public record SubmissionInput(
            BigDecimal amount,
            String transactionId,
            String vehicleNumber,
            LocalDate expenseDate
    ) {}

    public record VerificationResult(
            boolean rejected,
            String verificationStatus, // AUTO_VERIFIED | PENDING_OWNER_APPROVAL | REJECTED
            boolean editedByDriver,
            List<String> fraudFlags,
            BigDecimal ocrAmountSnapshot,
            BigDecimal allowedDriverCeiling
    ) {}

    public BigDecimal computeAllowedCeiling(BigDecimal ocrAmount) {
        if (ocrAmount == null || ocrAmount.compareTo(BigDecimal.ZERO) <= 0) {
            return null;
        }
        BigDecimal pctCap = ocrAmount.multiply(maxMarkupPct);
        BigDecimal delta = pctCap.min(maxMarkupAbs);
        return ocrAmount.add(delta).setScale(2, RoundingMode.HALF_UP);
    }

    public VerificationResult verify(
            ReceiptScan scan,
            String activeTripVehicleNumber,
            SubmissionInput input,
            boolean duplicateReceiptHash,
            boolean duplicateTransactionId
    ) {
        List<String> flags = new ArrayList<>();
        BigDecimal ocrAmt = scan.getOcrExtractedAmount();
        BigDecimal submittedAmt = input.amount();
        BigDecimal ceiling = scan.getAllowedDriverCeiling() != null
                ? scan.getAllowedDriverCeiling()
                : computeAllowedCeiling(ocrAmt);

        if (submittedAmt == null || submittedAmt.compareTo(BigDecimal.ZERO) <= 0) {
            flags.add("INVALID_AMOUNT");
            return new VerificationResult(true, "REJECTED", true, flags, ocrAmt, ceiling);
        }

        boolean editedAmt = ocrAmt == null || submittedAmt.compareTo(ocrAmt) != 0;
        boolean editedTxn = changed(scan.getOcrTransactionId(), input.transactionId());
        boolean editedVeh = changed(scan.getOcrVehicleNumber(), input.vehicleNumber());
        boolean editedDate = changedDate(scan.getOcrDate(), input.expenseDate());

        if (editedAmt || editedTxn || editedVeh || editedDate) {
            flags.add("DRIVER_EDITED_OCR_FIELDS");
        }
        if (duplicateReceiptHash) {
            flags.add("DUPLICATE_RECEIPT_IMAGE");
        }
        if (duplicateTransactionId) {
            flags.add("DUPLICATE_TRANSACTION_ID");
        }
        if (ocrAmt == null) {
            flags.add("MISSING_OCR_AMOUNT");
        } else if (ceiling != null && submittedAmt.compareTo(ceiling) > 0) {
            flags.add("AMOUNT_EXCEEDS_OCR_CEILING");
        }

        if (activeTripVehicleNumber != null && input.vehicleNumber() != null) {
            String tripPlate = normalizePlate(activeTripVehicleNumber);
            String subPlate = normalizePlate(input.vehicleNumber());
            if (!tripPlate.isBlank() && !subPlate.isBlank() && !tripPlate.equals(subPlate)) {
                flags.add("VEHICLE_MISMATCH_WITH_TRIP");
            }
        }

        if (duplicateReceiptHash || duplicateTransactionId) {
            return new VerificationResult(true, "REJECTED", editedAmt, flags, ocrAmt, ceiling);
        }

        boolean needsOwnerApproval =
                scan.isNeedsManualReview()
                        || editedAmt
                        || flags.contains("MISSING_OCR_AMOUNT")
                        || flags.contains("AMOUNT_EXCEEDS_OCR_CEILING")
                        || flags.contains("VEHICLE_MISMATCH_WITH_TRIP");

        String status = needsOwnerApproval ? "PENDING_OWNER_APPROVAL" : "AUTO_VERIFIED";
        return new VerificationResult(false, status, editedAmt, flags, ocrAmt, ceiling);
    }

    private static boolean changed(String a, String b) {
        String na = a == null ? "" : a.trim().toUpperCase(Locale.ROOT);
        String nb = b == null ? "" : b.trim().toUpperCase(Locale.ROOT);
        return !na.equals(nb);
    }

    private static boolean changedDate(LocalDate a, LocalDate b) {
        if (a == null && b == null) return false;
        if (a == null || b == null) return true;
        return !a.equals(b);
    }

    private static String normalizePlate(String plate) {
        return plate.replaceAll("[^A-Za-z0-9]", "").toUpperCase(Locale.ROOT);
    }
}
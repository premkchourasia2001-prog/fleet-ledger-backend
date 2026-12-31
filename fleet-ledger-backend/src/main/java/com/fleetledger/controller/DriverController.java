package com.fleetledger.controller;

import com.fleetledger.model.Expense;
import com.fleetledger.model.IndianLanguage;
import com.fleetledger.model.ReceiptScan;
import com.fleetledger.model.Role;
import com.fleetledger.model.Trip;
import com.fleetledger.model.User;
import com.fleetledger.model.Vehicle;
import com.fleetledger.repository.ExpenseRepository;
import com.fleetledger.repository.ReceiptScanRepository;
import com.fleetledger.repository.TripRepository;
import com.fleetledger.repository.UserRepository;
import com.fleetledger.repository.VehicleRepository;
import com.fleetledger.security.AuthenticatedUser;
import com.fleetledger.security.UploadValidationService;
import com.fleetledger.service.ExpenseVerificationService;
import com.fleetledger.service.FileStorageService;
import com.fleetledger.service.OcrExtractionService;
import com.fleetledger.service.RealtimeEventService;
import com.fleetledger.service.RegionalTextNormalizer;
import com.fleetledger.service.SubscriptionAndCouponService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

import java.io.IOException;
import java.math.BigDecimal;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

@Slf4j
@RestController
@RequestMapping("/api/driver")
@PreAuthorize("hasAnyRole('DRIVER', 'SUPER_OWNER')")
@RequiredArgsConstructor
public class DriverController {

    private final UserRepository userRepository;
    private final TripRepository tripRepository;
    private final VehicleRepository vehicleRepository;
    private final ExpenseRepository expenseRepository;
    private final ReceiptScanRepository receiptScanRepository;
    private final FileStorageService fileStorageService;
    private final UploadValidationService uploadValidationService;
    private final OcrExtractionService ocrExtractionService;
    private final ExpenseVerificationService expenseVerificationService;
    private final RealtimeEventService realtimeEventService;
    private final SubscriptionAndCouponService subscriptionService;

    public record CompleteTripRequest(Long endOdometer, Double latitude, Double longitude) {}

    public record CompleteTripResponse(
            Long tripId,
            String status,
            String source,
            String destination,
            Long startOdometer,
            Long endOdometer,
            Long distanceKm,
            Instant startedAt,
            Instant completedAt
    ) {
        static CompleteTripResponse from(Trip trip) {
            Long start = trip.getStartOdometer();
            Long end = trip.getEndOdometer();
            Long distance = (start != null && end != null && end >= start) ? (end - start) : null;
            return new CompleteTripResponse(
                    trip.getId(),
                    trip.getStatus(),
                    trip.getOrigin(),
                    trip.getDestination(),
                    start,
                    end,
                    distance,
                    trip.getStartedAt(),
                    trip.getCompletedAt()
            );
        }
    }

    public record TripExpensesResponse(
            Long tripId,
            BigDecimal totalExpense,
            int expenseCount,
            List<Expense> expenses
    ) {}

    public record ConfirmExpenseRequest(
            String scanId,
            Long tripId,
            String category,
            String paymentMode,
            BigDecimal amount,
            BigDecimal liters,
            Long odometerReading,
            Double latitude,
            Double longitude,
            String transactionId,
            String vehicleNumber,
            LocalDate expenseDate,
            String notes
    ) {}

    public record DriverProfileResponse(
            Long id,
            String name,
            String email,
            String phone,
            Role role,
            Long ownerId,
            String photoUrl,
            boolean active
    ) {
        static DriverProfileResponse from(User u) {
            return new DriverProfileResponse(
                    u.getId(),
                    u.getName(),
                    u.getEmail(),
                    u.getPhone(),
                    u.getRole(),
                    u.getOwnerId(),
                    u.getPhotoUrl(),
                    u.isActive()
            );
        }
    }

    @GetMapping("/profile")
    public DriverProfileResponse getProfile(@AuthenticationPrincipal AuthenticatedUser user) {
        AuthenticatedUser principal = requireUser(user);
        User driver = userRepository.findById(principal.id())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Driver not found"));
        return DriverProfileResponse.from(driver);
    }

    @PostMapping(value = "/profile/photo", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<?> uploadPhoto(
            @AuthenticationPrincipal AuthenticatedUser user,
            @RequestParam("file") MultipartFile file
    ) {
        AuthenticatedUser principal = requireUser(user);
        validateMediaUpload(file);
        User driver = userRepository.findById(principal.id())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Driver not found"));

        String previousUrl = driver.getPhotoUrl();
        String url = fileStorageService.storePhotoForUser(file, "drivers", principal, principal.id());
        driver.setPhotoUrl(url);
        userRepository.save(driver);

        if (hasNonBlankUrl(previousUrl) && !previousUrl.equals(url)) {
            deleteImageSafely(previousUrl);
        }

        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(Map.of("photoUrl", url));
    }

    @GetMapping("/trips/active")
    public ResponseEntity<?> getActiveTrip(@AuthenticationPrincipal AuthenticatedUser user) {
        AuthenticatedUser principal = requireUser(user);
        return tripRepository.findFirstByDriverIdAndStatusOrderByStartedAtDesc(principal.id(), "LIVE")
                .<ResponseEntity<?>>map(ResponseEntity::ok)
                .orElse(ResponseEntity.ok(Map.of("activeTrip", "NONE")));
    }

    @GetMapping("/trips/{tripId}/expenses")
    public ResponseEntity<TripExpensesResponse> getTripExpenses(
            @AuthenticationPrincipal AuthenticatedUser user,
            @PathVariable Long tripId
    ) {
        AuthenticatedUser principal = requireUser(user);
        Trip trip = requireAuthorizedTrip(principal, tripId);

        List<Expense> expenses = expenseRepository.findAllByTripIdOrderByCreatedAtDesc(trip.getId());
        BigDecimal totalExpense = expenses.stream()
                .map(Expense::getAmount)
                .filter(Objects::nonNull)
                .reduce(BigDecimal.ZERO, BigDecimal::add);

        return ResponseEntity.ok(new TripExpensesResponse(
                trip.getId(),
                totalExpense,
                expenses.size(),
                expenses
        ));
    }

    @PostMapping("/expenses/voice")
    public Map<String, Object> parseVoiceExpense(
            @RequestParam("transcript") String transcript,
            @RequestParam(value = "latitude", required = false) Double latitude,
            @RequestParam(value = "longitude", required = false) Double longitude
    ) {
        if (transcript == null || transcript.isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "transcript is required");
        }
        String normalized = RegionalTextNormalizer.normalizeHinglishSpokenNumbers(transcript);
        String category = RegionalTextNormalizer.detectCategoryFromVoice(normalized);
        BigDecimal amount = RegionalTextNormalizer.extractFirstAmount(normalized);
        BigDecimal liters = RegionalTextNormalizer.extractLiters(normalized);

        Map<String, Object> res = new LinkedHashMap<>();
        res.put("parsedCategory", category);
        res.put("parsedAmount", amount);
        res.put("parsedLiters", liters);
        res.put("cleanText", normalized);
        res.put("latitude", latitude);
        res.put("longitude", longitude);
        return res;
    }

    @PostMapping(
            value = {"/expenses/scan", "/receipts/scan"},
            consumes = MediaType.MULTIPART_FORM_DATA_VALUE
    )
    public Map<String, Object> scanReceipt(
            @AuthenticationPrincipal AuthenticatedUser user,
            @RequestParam("file") MultipartFile file,
            @RequestParam(value = "language", defaultValue = "ENGLISH") String language,
            @RequestParam(value = "tripId", required = false) Long tripId
    ) {
        AuthenticatedUser principal = requireUser(user);
        validateOcrUpload(file);
        Long ownerId = resolveOwnerId(principal);
        if (principal.role() == Role.DRIVER) {
            subscriptionService.requireActiveSubscription(ownerId);
        }

        if (tripId != null) {
            requireAuthorizedTrip(principal, tripId);
        }

        byte[] fileBytes;
        try {
            fileBytes = file.getBytes();
        } catch (IOException e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Failed to read uploaded receipt", e);
        }

        String sha256 = computeSha256(fileBytes);
        IndianLanguage lang = IndianLanguage.fromCodeOrName(language);
        String imageUrl = fileStorageService.storePhotoForUser(file, "receipts", principal, principal.id());
        OcrExtractionService.OcrResult ocr = ocrExtractionService.processReceipt(file, lang);

        LocalDate ocrDate = parseLocalDateSafe(ocr.getExtractedDate());
        BigDecimal ceiling = expenseVerificationService.computeAllowedCeiling(ocr.getExtractedAmount());
        String scanId = UUID.randomUUID().toString();

        ReceiptScan scan = ReceiptScan.builder()
                .scanId(scanId)
                .ownerId(ownerId)
                .driverId(principal.id())
                .tripId(tripId)
                .receiptImageUrl(imageUrl)
                .receiptSha256(sha256)
                .languageUsed(lang.name())
                .ocrExtractedAmount(ocr.getExtractedAmount())
                .ocrFareAmount(ocr.getFareAmount())
                .ocrPenaltyAmount(ocr.getPenaltyAmount())
                .ocrTransactionId(ocr.getTransactionId())
                .ocrVehicleNumber(ocr.getVehicleNumber())
                .ocrDate(ocrDate)
                .ocrTime(ocr.getExtractedTime())
                .ocrDetectedCategory(ocr.getDetectedCategory())
                .ocrConfidence(ocr.getConfidence())
                .needsManualReview(true)
                .allowedDriverCeiling(ceiling)
                .ocrRawText(ocr.getRawText())
                .status("DRAFT_REVIEW")
                .build();
        receiptScanRepository.save(scan);

        boolean duplicateReceipt = expenseRepository.existsByOwnerIdAndReceiptSha256(ownerId, sha256);
        boolean duplicateTxn = ocr.getTransactionId() != null && !ocr.getTransactionId().isBlank()
                && expenseRepository.existsByOwnerIdAndTransactionIdIgnoreCase(ownerId, ocr.getTransactionId().trim());

        Map<String, Object> integrity = new LinkedHashMap<>();
        integrity.put("receiptSha256", sha256);
        integrity.put("allowedDriverCeiling", ceiling);
        integrity.put("duplicateReceiptImage", duplicateReceipt);
        integrity.put("duplicateTransactionId", duplicateTxn);

        Map<String, Object> res = new LinkedHashMap<>();
        res.put("scanId", scanId);
        res.put("receiptImageUrl", imageUrl);
        res.put("languageUsed", lang.name());
        res.put("tripId", tripId != null ? tripId : 0L);
        res.put("requiresManualReviewTab", true);
        res.put("integrity", integrity);
        res.put("ocr", ocr);
        return res;
    }

    @PostMapping("/expenses/confirm")
    @Transactional
    public ResponseEntity<?> confirmScannedExpense(
            @AuthenticationPrincipal AuthenticatedUser user,
            @RequestBody ConfirmExpenseRequest req
    ) {
        AuthenticatedUser principal = requireUser(user);
        if (req == null || req.scanId() == null || req.scanId().isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "scanId is required");
        }
        if (req.amount() == null || req.amount().compareTo(BigDecimal.ZERO) <= 0) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Expense amount must be greater than zero");
        }

        Long ownerId = resolveOwnerId(principal);
        if (principal.role() == Role.DRIVER) {
            subscriptionService.requireActiveSubscription(ownerId);
        }

        ReceiptScan scan = receiptScanRepository.findByScanIdAndDriverId(req.scanId().trim(), principal.id())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Receipt scan not found for this driver"));

        if (!"DRAFT_REVIEW".equals(scan.getStatus())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Receipt scan has already been processed");
        }

        Long effectiveTripId = req.tripId() != null ? req.tripId() : scan.getTripId();
        Trip trip = effectiveTripId != null ? requireAuthorizedTrip(principal, effectiveTripId) : null;

        String activeTripVehicleNumber = null;
        if (trip != null && trip.getVehicleId() != null) {
            activeTripVehicleNumber = vehicleRepository.findById(trip.getVehicleId())
                    .map(Vehicle::getRegistrationNumber)
                    .orElse(null);
        }

        String txnId = (req.transactionId() != null && !req.transactionId().isBlank())
                ? req.transactionId().trim()
                : scan.getOcrTransactionId();

        boolean duplicateReceipt = expenseRepository.existsByOwnerIdAndReceiptSha256(ownerId, scan.getReceiptSha256());
        boolean duplicateTxn = txnId != null && !txnId.isBlank()
                && expenseRepository.existsByOwnerIdAndTransactionIdIgnoreCase(ownerId, txnId);

        ExpenseVerificationService.VerificationResult verification = expenseVerificationService.verify(
                scan,
                activeTripVehicleNumber,
                new ExpenseVerificationService.SubmissionInput(
                        req.amount(),
                        txnId,
                        req.vehicleNumber() != null ? req.vehicleNumber() : scan.getOcrVehicleNumber(),
                        req.expenseDate() != null ? req.expenseDate() : scan.getOcrDate()
                ),
                duplicateReceipt,
                duplicateTxn
        );

        if (verification.rejected()) {
            scan.setStatus("REJECTED");
            receiptScanRepository.save(scan);
            return ResponseEntity.status(HttpStatus.CONFLICT).body(Map.of(
                    "rejected", true,
                    "verificationStatus", verification.verificationStatus(),
                    "fraudFlags", verification.fraudFlags()
            ));
        }

        String category = (req.category() != null && !req.category().isBlank())
                ? req.category().trim()
                : (scan.getOcrDetectedCategory() != null ? scan.getOcrDetectedCategory() : "GENERAL_EXPENSE");

        String paymentMode = (req.paymentMode() != null && !req.paymentMode().isBlank())
                ? req.paymentMode().trim()
                : "DRIVER_CASH";

        String flagsJoined = verification.fraudFlags().isEmpty()
                ? null
                : String.join(",", verification.fraudFlags());

        boolean needsApproval = "PENDING_OWNER_APPROVAL".equals(verification.verificationStatus());

        Expense expense = Expense.builder()
                .ownerId(ownerId)
                .tripId(effectiveTripId)
                .vehicleId(trip != null ? trip.getVehicleId() : null)
                .driverId(principal.id())
                .scanId(scan.getScanId())
                .receiptSha256(scan.getReceiptSha256())
                .transactionId(txnId)
                .vehicleNumber(req.vehicleNumber() != null ? req.vehicleNumber().trim() : scan.getOcrVehicleNumber())
                .expenseDate(req.expenseDate() != null ? req.expenseDate() : scan.getOcrDate())
                .category(category)
                .paymentMode(paymentMode)
                .amount(req.amount())
                .ocrAmountSnapshot(verification.ocrAmountSnapshot())
                .liters(req.liters())
                .odometerReading(req.odometerReading())
                .latitude(req.latitude())
                .longitude(req.longitude())
                .receiptImageUrl(scan.getReceiptImageUrl())
                .notes(req.notes())
                .verificationStatus(verification.verificationStatus())
                .fraudFlags(flagsJoined)
                .editedByDriver(verification.editedByDriver())
                .flaggedForReview(needsApproval)
                .build();

        Expense saved = expenseRepository.save(expense);

        scan.setStatus("CONFIRMED");
        scan.setExpenseId(saved.getId());
        receiptScanRepository.save(scan);

        String eventName = needsApproval ? "expense.pending_review" : "expense.created";
        publishSafely(ownerId, eventName, saved);

        Map<String, Object> response = new LinkedHashMap<>();
        response.put("expense", saved);
        response.put("verificationStatus", verification.verificationStatus());
        response.put("editedByDriver", verification.editedByDriver());
        response.put("ocrAmountSnapshot", verification.ocrAmountSnapshot());
        response.put("allowedDriverCeiling", verification.allowedDriverCeiling());
        response.put("fraudFlags", verification.fraudFlags());
        return ResponseEntity.ok(response);
    }

    @PostMapping({"/expenses", "/expenses/manual"})
    @Transactional
    public Expense addManualExpense(
            @AuthenticationPrincipal AuthenticatedUser user,
            @RequestBody Expense expense
    ) {
        AuthenticatedUser principal = requireUser(user);
        if (expense == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Expense payload is required");
        }
        if (expense.getAmount() == null || expense.getAmount().compareTo(BigDecimal.ZERO) <= 0) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Expense amount must be greater than zero");
        }

        Long ownerId = resolveOwnerId(principal);
        if (principal.role() == Role.DRIVER) {
            subscriptionService.requireActiveSubscription(ownerId);
        }

        Trip trip = expense.getTripId() != null ? requireAuthorizedTrip(principal, expense.getTripId()) : null;

        expense.setId(null);
        expense.setOwnerId(ownerId);
        expense.setDriverId(principal.id());
        if (trip != null) {
            expense.setVehicleId(trip.getVehicleId());
            if ((expense.getVehicleNumber() == null || expense.getVehicleNumber().isBlank())
                    && trip.getVehicleId() != null) {
                vehicleRepository.findById(trip.getVehicleId())
                        .ifPresent(v -> expense.setVehicleNumber(v.getRegistrationNumber()));
            }
        } else {
            expense.setVehicleId(null);
        }
        expense.setScanId(null);
        expense.setOcrAmountSnapshot(null);
        expense.setEditedByDriver(true);
        expense.setVerificationStatus("PENDING_OWNER_APPROVAL");
        expense.setFlaggedForReview(true);
        if (expense.getCategory() == null || expense.getCategory().isBlank()) {
            expense.setCategory("GENERAL_EXPENSE");
        }
        if (expense.getPaymentMode() == null || expense.getPaymentMode().isBlank()) {
            expense.setPaymentMode("DRIVER_CASH");
        }
        if (expense.getExpenseDate() == null) {
            expense.setExpenseDate(LocalDate.now());
        }
        if (expense.getFraudFlags() == null || expense.getFraudFlags().isBlank()) {
            expense.setFraudFlags("MANUAL_ENTRY_NO_OCR");
        }

        Expense saved = expenseRepository.save(expense);
        publishSafely(ownerId, "expense.pending_review", saved);
        return saved;
    }

    @PutMapping("/trips/{tripId}/complete")
    @Transactional
    public CompleteTripResponse completeTrip(
            @AuthenticationPrincipal AuthenticatedUser user,
            @PathVariable Long tripId,
            @RequestBody(required = false) CompleteTripRequest req
    ) {
        AuthenticatedUser principal = requireUser(user);
        Trip trip = requireAuthorizedTrip(principal, tripId);

        if ("COMPLETED".equalsIgnoreCase(trip.getStatus())) {
            return CompleteTripResponse.from(trip);
        }

        Long endOdometer = (req != null && req.endOdometer() != null)
                ? req.endOdometer()
                : (trip.getEndOdometer() != null ? trip.getEndOdometer() : trip.getStartOdometer());
        if (trip.getStartOdometer() != null && endOdometer != null && endOdometer < trip.getStartOdometer()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "endOdometer cannot be less than startOdometer");
        }

        trip.setEndOdometer(endOdometer);
        if (req != null) {
            if (req.latitude() != null) {
                trip.setLastLatitude(req.latitude());
            }
            if (req.longitude() != null) {
                trip.setLastLongitude(req.longitude());
            }
        }
        trip.setStatus("COMPLETED");
        trip.setCompletedAt(Instant.now());
        Trip saved = tripRepository.save(trip);

        cleanupTripReceipts(tripId, principal.id());

        if (saved.getVehicleId() != null
                && !tripRepository.existsByVehicleIdAndStatusIn(saved.getVehicleId(), List.of("LIVE", "IN_PROGRESS"))) {
            vehicleRepository.findById(saved.getVehicleId()).ifPresent(v -> {
                v.setStatus("NOT_ASSIGNED");
                vehicleRepository.save(v);
            });
        }

        Long targetOwnerId = saved.getOwnerId() != null ? saved.getOwnerId() : resolveOwnerId(principal);
        publishSafely(targetOwnerId, "trip.completed", saved);
        return CompleteTripResponse.from(saved);
    }

    private Trip requireAuthorizedTrip(AuthenticatedUser principal, Long tripId) {
        if (tripId == null || tripId <= 0) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "tripId must be positive");
        }
        Trip trip = tripRepository.findById(tripId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Trip not found"));

        if (principal.role() == Role.DRIVER) {
            Long ownerId = resolveOwnerId(principal);
            if (!principal.id().equals(trip.getDriverId())
                    || (trip.getOwnerId() != null && !ownerId.equals(trip.getOwnerId()))) {
                throw new AccessDeniedException("Not authorized to access this trip");
            }
        }
        return trip;
    }

    private void cleanupTripReceipts(Long tripId, Long driverId) {
        List<Expense> tripExpenses = expenseRepository.findAllByTripIdOrderByCreatedAtDesc(tripId);
        boolean anyExpenseUpdated = false;
        Set<String> cleanedScanIds = new HashSet<>();

        for (Expense expense : tripExpenses) {
            String imageUrl = expense.getReceiptImageUrl();
            if (hasNonBlankUrl(imageUrl)) {
                deleteImageSafely(imageUrl);
                expense.setReceiptImageUrl(null);
                anyExpenseUpdated = true;
            }

            String scanId = expense.getScanId();
            if (scanId != null && !scanId.isBlank()) {
                String cleanScanId = scanId.trim();
                if (cleanedScanIds.add(cleanScanId)) {
                    receiptScanRepository.findByScanIdAndDriverId(cleanScanId, driverId)
                            .or(() -> receiptScanRepository.findByScanId(cleanScanId))
                            .ifPresent(scan -> {
                                if (hasNonBlankUrl(scan.getReceiptImageUrl())) {
                                    deleteImageSafely(scan.getReceiptImageUrl());
                                }
                                receiptScanRepository.delete(scan);
                            });
                }
            }
        }

        if (anyExpenseUpdated) {
            expenseRepository.saveAll(tripExpenses);
        }

        List<ReceiptScan> tripScans = receiptScanRepository.findAllByTripId(tripId);
        List<ReceiptScan> remainingScans = new ArrayList<>();
        for (ReceiptScan scan : tripScans) {
            String scanId = scan.getScanId();
            if (scanId != null && cleanedScanIds.contains(scanId.trim())) {
                continue;
            }
            if (hasNonBlankUrl(scan.getReceiptImageUrl())) {
                deleteImageSafely(scan.getReceiptImageUrl());
            }
            remainingScans.add(scan);
        }
        if (!remainingScans.isEmpty()) {
            receiptScanRepository.deleteAll(remainingScans);
        }
    }

    private void deleteImageSafely(String imageUrl) {
        if (!hasNonBlankUrl(imageUrl)) {
            return;
        }
        try {
            fileStorageService.deleteByUrl(imageUrl);
        } catch (Exception ex) {
            log.warn("Failed to delete receipt image {} during cleanup", imageUrl, ex);
        }
    }

    private static boolean hasNonBlankUrl(String url) {
        return url != null && !url.isBlank() && !"null".equalsIgnoreCase(url.trim());
    }

    private void publishSafely(Long ownerId, String eventName, Object payload) {
        if (ownerId == null) return;
        try {
            realtimeEventService.publishToOwner(ownerId, eventName, payload);
        } catch (Exception ex) {
            log.warn("Failed to publish realtime event {} for owner {}", eventName, ownerId, ex);
        }
    }

    private static AuthenticatedUser requireUser(AuthenticatedUser user) {
        if (user == null || user.id() == null) {
            throw new AccessDeniedException("Unauthenticated");
        }
        return user;
    }

    private static Long resolveOwnerId(AuthenticatedUser user) {
        return user.ownerId() != null ? user.ownerId() : user.id();
    }

    private void validateMediaUpload(MultipartFile file) {
        try {
            uploadValidationService.validateMedia(file);
        } catch (IllegalArgumentException ex) {
            HttpStatus status = isSizeRejection(ex) ? HttpStatus.PAYLOAD_TOO_LARGE : HttpStatus.BAD_REQUEST;
            throw new ResponseStatusException(status, ex.getMessage(), ex);
        }
    }

    private void validateOcrUpload(MultipartFile file) {
        try {
            uploadValidationService.validateOcrDocument(file);
        } catch (IllegalArgumentException ex) {
            HttpStatus status = isSizeRejection(ex) ? HttpStatus.PAYLOAD_TOO_LARGE : HttpStatus.BAD_REQUEST;
            throw new ResponseStatusException(status, ex.getMessage(), ex);
        }
    }

    private static boolean isSizeRejection(IllegalArgumentException ex) {
        String msg = ex.getMessage();
        return msg != null && msg.toLowerCase().contains("exceeds maximum allowed size");
    }

    private static LocalDate parseLocalDateSafe(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            return LocalDate.parse(value.trim());
        } catch (Exception ignored) {
            return null;
        }
    }

    private static String computeSha256(byte[] bytes) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hash = digest.digest(bytes);
            StringBuilder hex = new StringBuilder(hash.length * 2);
            for (byte b : hash) {
                hex.append(Character.forDigit((b >>> 4) & 0xF, 16));
                hex.append(Character.forDigit(b & 0xF, 16));
            }
            return hex.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }
}
package com.fleetledger.controller;

import com.fleetledger.dto.BillingDtos.CancelQueuedPlanRequest;
import com.fleetledger.dto.BillingDtos.CancelQueuedPlanResponse;
import com.fleetledger.dto.BillingDtos.RefundStatusDto;
import com.fleetledger.dto.BillingDtos.SubscriptionHistoryDto;
import com.fleetledger.model.AntiTheftSettings;
import com.fleetledger.model.Coupon;
import com.fleetledger.model.DeleteResponse;
import com.fleetledger.model.Expense;
import com.fleetledger.model.OwnerSubscription;
import com.fleetledger.model.PaymentTransaction;
import com.fleetledger.model.Role;
import com.fleetledger.model.SubscriptionPlan;
import com.fleetledger.model.SubscriptionStatus;
import com.fleetledger.model.Trip;
import com.fleetledger.model.TripLocationResponse;
import com.fleetledger.model.UpdateTripRequest;
import com.fleetledger.model.User;
import com.fleetledger.model.Vehicle;
import com.fleetledger.repository.AntiTheftSettingsRepository;
import com.fleetledger.repository.ExpenseRepository;
import com.fleetledger.repository.ReceiptScanRepository;
import com.fleetledger.repository.TripRepository;
import com.fleetledger.repository.UserRepository;
import com.fleetledger.repository.VehicleRepository;
import com.fleetledger.security.AuthenticatedUser;
import com.fleetledger.service.FileStorageService;
import com.fleetledger.service.LiveTrackingService;
import com.fleetledger.service.RazorpayBillingService;
import com.fleetledger.service.RealtimeEventService;
import com.fleetledger.service.SubscriptionAndCouponService;
import com.fleetledger.service.TripSummaryPdfService;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestMethod;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

@RestController
@RequestMapping("/api/owner")
@PreAuthorize("hasAnyRole('OWNER', 'SUPER_OWNER')")
public class OwnerController {

    private final VehicleRepository vehicleRepository;
    private final UserRepository userRepository;
    private final TripRepository tripRepository;
    private final ExpenseRepository expenseRepository;
    private final ReceiptScanRepository receiptScanRepository;
    private final AntiTheftSettingsRepository antiTheftRepository;
    private final SubscriptionAndCouponService subscriptionService;
    private final RazorpayBillingService razorpayBillingService;
    private final RealtimeEventService realtimeEventService;
    private final FileStorageService fileStorageService;
    private final LiveTrackingService liveTrackingService;
    private final TripSummaryPdfService tripSummaryPdfService;

    public OwnerController(
            VehicleRepository vehicleRepository,
            UserRepository userRepository,
            TripRepository tripRepository,
            ExpenseRepository expenseRepository,
            ReceiptScanRepository receiptScanRepository,
            AntiTheftSettingsRepository antiTheftRepository,
            SubscriptionAndCouponService subscriptionService,
            RazorpayBillingService razorpayBillingService,
            RealtimeEventService realtimeEventService,
            FileStorageService fileStorageService,
            LiveTrackingService liveTrackingService,
            TripSummaryPdfService tripSummaryPdfService
    ) {
        this.vehicleRepository = vehicleRepository;
        this.userRepository = userRepository;
        this.tripRepository = tripRepository;
        this.expenseRepository = expenseRepository;
        this.receiptScanRepository = receiptScanRepository;
        this.antiTheftRepository = antiTheftRepository;
        this.subscriptionService = subscriptionService;
        this.razorpayBillingService = razorpayBillingService;
        this.realtimeEventService = realtimeEventService;
        this.fileStorageService = fileStorageService;
        this.liveTrackingService = liveTrackingService;
        this.tripSummaryPdfService = tripSummaryPdfService;
    }

    public record ApplyCouponRequest(Long planId, String billingCycle, String couponCode) {}
    public record RechargeRequest(BigDecimal amount, String reference) {}
    public record ReviewExpenseRequest(String decision, BigDecimal adjustedAmount, String reason) {}
    public record VerifyPaymentRequest(
            String razorpayOrderId,
            String razorpayPaymentId,
            String razorpaySignature
    ) {}
    public record UpdateVehicleRequest(
            String registrationNumber,
            String model,
            String status,
            String preferredLanguage,
            BigDecimal fastagBalance,
            BigDecimal expectedMileageKmpl,
            BigDecimal tankCapacityLiters,
            LocalDate insuranceExpiryDate,
            LocalDate permitExpiryDate,
            LocalDate pucExpiryDate,
            String photoUrl
    ) {}
    public record OwnerTripExpensesResponse(
            Long tripId,
            BigDecimal totalExpense,
            int expenseCount,
            long pendingReviewCount,
            List<Expense> expenses
    ) {}
    public record OwnerTripDetailsResponse(
            Trip trip,
            BigDecimal totalExpense,
            int expenseCount,
            long pendingReviewCount,
            List<Expense> expenses
    ) {}
    public record OwnerReportSummaryResponse(
            String range,
            Instant since,
            long totalTrips,
            long liveTrips,
            long completedTrips,
            BigDecimal totalRevenueInr,
            BigDecimal totalExpensesInr,
            BigDecimal netMarginInr,
            BigDecimal totalAdvancesInr,
            long pendingReviewCount,
            long flaggedExpensesCount
    ) {}
    public record PublicCouponResponse(
            Long id,
            String code,
            BigDecimal discountPercent,
            BigDecimal maxDiscountAmountInr,
            Integer remainingCount,
            boolean active
    ) {
        static PublicCouponResponse from(Coupon c) {
            Integer remaining = null;
            if (c.getMaxTotalUses() != null) {
                remaining = Math.max(0, c.getMaxTotalUses() - c.getUsedCount());
            }
            return new PublicCouponResponse(
                    c.getId(),
                    c.getCode(),
                    c.getDiscountPercent(),
                    c.getMaxDiscountAmountInr(),
                    remaining,
                    c.isActive()
            );
        }
    }

    private Long resolveOwnerId(AuthenticatedUser user, Long overrideOwnerId) {
        if (user == null) {
            throw new AccessDeniedException("Unauthenticated");
        }
        if (user.role() == Role.SUPER_OWNER && overrideOwnerId != null) {
            if (overrideOwnerId <= 0) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "ownerId must be positive");
            }
            return overrideOwnerId;
        }
        return user.ownerId() != null ? user.ownerId() : user.userId();
    }

    private void requireActiveSubscription(AuthenticatedUser user, Long targetOwnerId) {
        if (user != null && user.role() == Role.SUPER_OWNER) {
            return;
        }
        OwnerSubscription sub = subscriptionService.requireActiveSubscription(targetOwnerId);
        if (sub.getStatus() != SubscriptionStatus.ACTIVE && sub.getStatus() != SubscriptionStatus.TRIAL) {
            throw new ResponseStatusException(
                    HttpStatus.PAYMENT_REQUIRED,
                    "Subscription is " + sub.getStatus() + ". Renew your plan to continue."
            );
        }
        if (sub.getEndsAt() != null && sub.getEndsAt().isBefore(Instant.now())) {
            throw new ResponseStatusException(
                    HttpStatus.PAYMENT_REQUIRED,
                    "Your subscription has expired. Renew your plan to continue."
            );
        }
    }

    private void assertVehicleQuota(AuthenticatedUser user, Long targetOwnerId) {
        if (user != null && user.role() == Role.SUPER_OWNER) {
            return;
        }
        subscriptionService.assertVehicleQuota(targetOwnerId, vehicleRepository.countByOwnerId(targetOwnerId));
    }

    @GetMapping("/dashboard/realtime")
    public Map<String, Object> getDashboard(
            @AuthenticationPrincipal AuthenticatedUser user,
            @RequestParam(required = false) Long ownerId
    ) {
        Long targetOwnerId = resolveOwnerId(user, ownerId);
        Map<String, Object> dashboard = new LinkedHashMap<>();
        dashboard.put("vehicles", vehicleRepository.findAllByOwnerId(targetOwnerId));
        dashboard.put("liveTrips", tripRepository.findAllByOwnerIdAndStatus(targetOwnerId, "LIVE"));
        dashboard.put("flaggedExpensesCount", expenseRepository.countByOwnerIdAndFlaggedForReviewTrue(targetOwnerId));
        dashboard.put(
                "pendingReviewCount",
                expenseRepository.countByOwnerIdAndVerificationStatus(targetOwnerId, "PENDING_OWNER_APPROVAL")
        );
        dashboard.put("streamEndpoint", "/api/owner/stream/realtime");
        return dashboard;
    }

    @GetMapping("/reports/summary")
    @Transactional(readOnly = true)
    public ResponseEntity<OwnerReportSummaryResponse> getReportSummary(
            @AuthenticationPrincipal AuthenticatedUser user,
            @RequestParam(required = false) Long ownerId,
            @RequestParam(defaultValue = "30d") String range
    ) {
        Long targetOwnerId = resolveOwnerId(user, ownerId);

        String normalizedRange = range == null ? "30d" : range.trim().toLowerCase(Locale.ROOT);
        Instant since = switch (normalizedRange) {
            case "7d" -> Instant.now().minusSeconds(7L * 24 * 3600);
            case "90d" -> Instant.now().minusSeconds(90L * 24 * 3600);
            case "all" -> Instant.EPOCH;
            default -> {
                normalizedRange = "30d";
                yield Instant.now().minusSeconds(30L * 24 * 3600);
            }
        };

        final String rangeKey = normalizedRange;
        final Instant cutoff = since;

        List<Trip> ownerTrips = tripRepository.findAllByOwnerIdOrderByStartedAtDesc(targetOwnerId).stream()
                .filter(t -> "all".equals(rangeKey) || t.getStartedAt() == null || !t.getStartedAt().isBefore(cutoff))
                .toList();

        List<Expense> ownerExpenses = expenseRepository.findAllByOwnerIdOrderByCreatedAtDesc(targetOwnerId).stream()
                .filter(e -> "all".equals(rangeKey) || e.getCreatedAt() == null || !e.getCreatedAt().isBefore(cutoff))
                .toList();

        long liveTrips = ownerTrips.stream()
                .filter(t -> "LIVE".equalsIgnoreCase(t.getStatus()))
                .count();
        long completedTrips = ownerTrips.stream()
                .filter(t -> "COMPLETED".equalsIgnoreCase(t.getStatus()))
                .count();

        BigDecimal totalRevenue = ownerTrips.stream()
                .map(Trip::getFreightAmount)
                .filter(Objects::nonNull)
                .reduce(BigDecimal.ZERO, BigDecimal::add);

        BigDecimal totalAdvances = ownerTrips.stream()
                .map(Trip::getAdvanceGiven)
                .filter(Objects::nonNull)
                .reduce(BigDecimal.ZERO, BigDecimal::add);

        BigDecimal totalExpenses = sumExpenses(ownerExpenses);
        BigDecimal netMargin = totalRevenue.subtract(totalExpenses);

        long pendingReview = ownerExpenses.stream()
                .filter(e -> "PENDING_OWNER_APPROVAL".equalsIgnoreCase(e.getVerificationStatus()))
                .count();
        long flagged = ownerExpenses.stream()
                .filter(Expense::isFlaggedForReview)
                .count();

        OwnerReportSummaryResponse response = new OwnerReportSummaryResponse(
                rangeKey,
                "all".equals(rangeKey) ? null : cutoff,
                ownerTrips.size(),
                liveTrips,
                completedTrips,
                totalRevenue,
                totalExpenses,
                netMargin,
                totalAdvances,
                pendingReview,
                flagged
        );

        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(response);
    }

    @GetMapping(value = "/stream/realtime", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter streamRealtime(
            @AuthenticationPrincipal AuthenticatedUser user,
            @RequestParam(required = false) Long ownerId
    ) {
        return realtimeEventService.subscribeOwner(resolveOwnerId(user, ownerId));
    }

    @GetMapping("/expenses/pending-review")
    public List<Expense> listPendingReviewExpenses(
            @AuthenticationPrincipal AuthenticatedUser user,
            @RequestParam(required = false) Long ownerId
    ) {
        Long targetOwnerId = resolveOwnerId(user, ownerId);
        return expenseRepository.findAllByOwnerIdAndVerificationStatusOrderByCreatedAtDesc(
                targetOwnerId,
                "PENDING_OWNER_APPROVAL"
        );
    }

    @PostMapping("/expenses/{expenseId}/review")
    @Transactional
    public Expense reviewExpense(
            @AuthenticationPrincipal AuthenticatedUser user,
            @PathVariable Long expenseId,
            @RequestParam(required = false) Long ownerId,
            @RequestBody ReviewExpenseRequest req
    ) {
        if (req == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Review request body is required");
        }
        Long targetOwnerId = resolveOwnerId(user, ownerId);
        requireActiveSubscription(user, targetOwnerId);

        Expense expense = expenseRepository.findById(expenseId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Expense not found"));
        if (!targetOwnerId.equals(expense.getOwnerId())) {
            throw new AccessDeniedException("Not authorized to review this expense");
        }

        String decision = req.decision() != null ? req.decision().trim().toUpperCase(Locale.ROOT) : "";
        String noteSuffix = (req.reason() != null && !req.reason().isBlank())
                ? " [Owner Review: " + req.reason().trim() + "]"
                : "";

        switch (decision) {
            case "APPROVE" -> {
                if (req.adjustedAmount() != null && req.adjustedAmount().compareTo(BigDecimal.ZERO) > 0) {
                    expense.setAmount(req.adjustedAmount());
                }
                expense.setVerificationStatus("APPROVED");
                expense.setFlaggedForReview(false);
                if (!noteSuffix.isBlank()) {
                    expense.setNotes((expense.getNotes() != null ? expense.getNotes() : "") + noteSuffix);
                }
                updateScanStatus(expense.getScanId(), "CONFIRMED");
            }
            case "SNAP_TO_OCR" -> {
                if (expense.getOcrAmountSnapshot() == null) {
                    throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "No OCR amount snapshot available for this expense");
                }
                expense.setAmount(expense.getOcrAmountSnapshot());
                expense.setVerificationStatus("APPROVED");
                expense.setFlaggedForReview(false);
                expense.setNotes((expense.getNotes() != null ? expense.getNotes() : "")
                        + " [Snapped to OCR: " + expense.getOcrAmountSnapshot() + "]" + noteSuffix);
                updateScanStatus(expense.getScanId(), "CONFIRMED");
            }
            case "REJECT" -> {
                expense.setVerificationStatus("REJECTED");
                expense.setFlaggedForReview(false);
                if (!noteSuffix.isBlank()) {
                    expense.setNotes((expense.getNotes() != null ? expense.getNotes() : "") + noteSuffix);
                }
                updateScanStatus(expense.getScanId(), "REJECTED");
            }
            default -> throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Unsupported review decision: " + req.decision());
        }

        Expense saved = expenseRepository.save(expense);
        realtimeEventService.publishToOwner(targetOwnerId, "expense.reviewed", saved);
        return saved;
    }

    private void updateScanStatus(String scanId, String status) {
        if (scanId == null || scanId.isBlank()) {
            return;
        }
        receiptScanRepository.findByScanId(scanId.trim()).ifPresent(scan -> {
            scan.setStatus(status);
            receiptScanRepository.save(scan);
        });
    }

    @GetMapping("/vehicles")
    public List<Vehicle> listVehicles(
            @AuthenticationPrincipal AuthenticatedUser user,
            @RequestParam(required = false) Long ownerId
    ) {
        return vehicleRepository.findAllByOwnerId(resolveOwnerId(user, ownerId));
    }

    @GetMapping("/vehicles/{vehicleId}")
    public Vehicle getVehicle(
            @AuthenticationPrincipal AuthenticatedUser user,
            @PathVariable Long vehicleId,
            @RequestParam(required = false) Long ownerId
    ) {
        return vehicleRepository.findByIdAndOwnerId(vehicleId, resolveOwnerId(user, ownerId))
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Vehicle not found"));
    }

    @PostMapping("/vehicles")
    public ResponseEntity<?> addVehicle(
            @AuthenticationPrincipal AuthenticatedUser user,
            @RequestParam(required = false) Long ownerId,
            @RequestBody Vehicle vehicle
    ) {
        if (vehicle == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Vehicle payload is required");
        }

        String regNo = vehicle.getRegistrationNumber() != null
                ? vehicle.getRegistrationNumber().trim().toUpperCase(Locale.ROOT)
                : "";
        if (regNo.isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "registrationNumber is required");
        }

        Long targetOwnerId = resolveOwnerId(user, ownerId);
        assertVehicleQuota(user, targetOwnerId);

        if (vehicleRepository.existsByRegistrationNumberIgnoreCase(regNo)) {
            return ResponseEntity.status(HttpStatus.CONFLICT)
                    .body(Map.of(
                            "error", "Vehicle with registrationNumber " + regNo + " already exists",
                            "registrationNumber", regNo
                    ));
        }

        vehicle.setId(null);
        vehicle.setPublicId(null);
        vehicle.setRegistrationNumber(regNo);
        vehicle.setOwnerId(targetOwnerId);

        if (vehicle.getStatus() == null || vehicle.getStatus().isBlank()) {
            vehicle.setStatus("NOT_ASSIGNED");
        } else {
            vehicle.setStatus(vehicle.getStatus().trim().toUpperCase(Locale.ROOT));
        }
        if (vehicle.getPreferredLanguage() == null || vehicle.getPreferredLanguage().isBlank()) {
            vehicle.setPreferredLanguage("ENGLISH");
        } else {
            vehicle.setPreferredLanguage(vehicle.getPreferredLanguage().trim().toUpperCase(Locale.ROOT));
        }
        if (vehicle.getFastagBalance() == null) {
            vehicle.setFastagBalance(BigDecimal.ZERO);
        }
        if (vehicle.getExpectedMileageKmpl() == null) {
            vehicle.setExpectedMileageKmpl(BigDecimal.valueOf(4.5));
        }

        try {
            Vehicle saved = vehicleRepository.save(vehicle);
            realtimeEventService.publishToOwner(targetOwnerId, "vehicle.created", saved);
            return ResponseEntity.status(HttpStatus.CREATED).body(saved);
        } catch (DataIntegrityViolationException ex) {
            return ResponseEntity.status(HttpStatus.CONFLICT)
                    .body(Map.of(
                            "error", "Vehicle with registrationNumber " + regNo + " already exists",
                            "registrationNumber", regNo
                    ));
        }
    }

    @RequestMapping(value = "/vehicles/{vehicleId}", method = {RequestMethod.PUT, RequestMethod.PATCH})
    @Transactional
    public Vehicle updateVehicle(
            @AuthenticationPrincipal AuthenticatedUser user,
            @PathVariable Long vehicleId,
            @RequestParam(required = false) Long ownerId,
            @RequestBody UpdateVehicleRequest req
    ) {
        if (req == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Vehicle update payload is required");
        }
        Long targetOwnerId = resolveOwnerId(user, ownerId);
        requireActiveSubscription(user, targetOwnerId);

        Vehicle vehicle = vehicleRepository.findByIdAndOwnerId(vehicleId, targetOwnerId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Vehicle not found"));

        if (req.registrationNumber() != null && !req.registrationNumber().isBlank()) {
            String regNo = req.registrationNumber().trim().toUpperCase(Locale.ROOT);
            if (!regNo.equalsIgnoreCase(vehicle.getRegistrationNumber())
                    && vehicleRepository.existsByRegistrationNumberIgnoreCase(regNo)) {
                throw new ResponseStatusException(
                        HttpStatus.CONFLICT,
                        "Vehicle with registrationNumber " + regNo + " already exists"
                );
            }
            vehicle.setRegistrationNumber(regNo);
        }
        if (req.model() != null) {
            vehicle.setModel(req.model().isBlank() ? null : req.model().trim());
        }
        if (req.status() != null && !req.status().isBlank()) {
            vehicle.setStatus(req.status().trim().toUpperCase(Locale.ROOT));
        }
        if (req.preferredLanguage() != null && !req.preferredLanguage().isBlank()) {
            vehicle.setPreferredLanguage(req.preferredLanguage().trim().toUpperCase(Locale.ROOT));
        }
        if (req.fastagBalance() != null) {
            vehicle.setFastagBalance(req.fastagBalance());
        }
        if (req.expectedMileageKmpl() != null) {
            vehicle.setExpectedMileageKmpl(req.expectedMileageKmpl());
        }
        if (req.tankCapacityLiters() != null) {
            vehicle.setTankCapacityLiters(req.tankCapacityLiters());
        }
        if (req.insuranceExpiryDate() != null) {
            vehicle.setInsuranceExpiryDate(req.insuranceExpiryDate());
        }
        if (req.permitExpiryDate() != null) {
            vehicle.setPermitExpiryDate(req.permitExpiryDate());
        }
        if (req.pucExpiryDate() != null) {
            vehicle.setPucExpiryDate(req.pucExpiryDate());
        }
        if (req.photoUrl() != null) {
            String nextUrl = req.photoUrl().trim();
            vehicle.setPhotoUrl(nextUrl.isEmpty() ? null : nextUrl);
        }

        Vehicle saved = vehicleRepository.save(vehicle);
        realtimeEventService.publishToOwner(targetOwnerId, "vehicle.updated", saved);
        return saved;
    }

    @DeleteMapping("/vehicles/{vehicleId}")
    @Transactional
    public ResponseEntity<DeleteResponse> deleteVehicle(
            @AuthenticationPrincipal AuthenticatedUser user,
            @PathVariable Long vehicleId,
            @RequestParam(required = false) Long ownerId
    ) {
        Long targetOwnerId = resolveOwnerId(user, ownerId);
        Vehicle vehicle = vehicleRepository.findByIdAndOwnerId(vehicleId, targetOwnerId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Vehicle not found"));

        if ("LIVE".equalsIgnoreCase(vehicle.getStatus())
                || tripRepository.existsByVehicleIdAndStatusIn(vehicleId, List.of("LIVE", "IN_PROGRESS"))) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Cannot delete a LIVE vehicle. End or reassign its active trip first."
            );
        }

        String oldPhotoUrl = vehicle.getPhotoUrl();
        tripRepository.detachVehicleFromTrips(vehicleId);
        vehicleRepository.delete(vehicle);
        fileStorageService.deleteByUrl(oldPhotoUrl);
        realtimeEventService.publishToOwner(targetOwnerId, "vehicle.deleted", Map.of("vehicleId", vehicleId));
        return ResponseEntity.ok(new DeleteResponse("VEHICLE", vehicleId, true, "Vehicle deleted"));
    }

    @PostMapping(value = "/vehicles/{vehicleId}/photo", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<?> uploadVehiclePhoto(
            @AuthenticationPrincipal AuthenticatedUser user,
            @PathVariable Long vehicleId,
            @RequestParam(required = false) Long ownerId,
            @RequestParam("file") MultipartFile file
    ) {
        if (file == null || file.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Photo file is required");
        }
        Long targetOwnerId = resolveOwnerId(user, ownerId);
        requireActiveSubscription(user, targetOwnerId);

        Vehicle vehicle = vehicleRepository.findByIdAndOwnerId(vehicleId, targetOwnerId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Vehicle not found"));

        String previousUrl = vehicle.getPhotoUrl();
        String url = fileStorageService.storePhotoForUser(file, "vehicles", user, null);
        vehicle.setPhotoUrl(url);
        vehicleRepository.save(vehicle);

        if (previousUrl != null && !previousUrl.equals(url)) {
            fileStorageService.deleteByUrl(previousUrl);
        }

        realtimeEventService.publishToOwner(targetOwnerId, "vehicle.updated", vehicle);
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(Map.of("photoUrl", url));
    }

    @PostMapping("/vehicles/{vehicleId}/fastag-recharge")
    @Transactional
    public Vehicle rechargeFastag(
            @AuthenticationPrincipal AuthenticatedUser user,
            @PathVariable Long vehicleId,
            @RequestParam(required = false) Long ownerId,
            @RequestBody RechargeRequest req
    ) {
        if (req == null || req.amount() == null || req.amount().compareTo(BigDecimal.ZERO) <= 0) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Recharge amount must be positive");
        }
        Long targetOwnerId = resolveOwnerId(user, ownerId);
        requireActiveSubscription(user, targetOwnerId);

        Vehicle vehicle = vehicleRepository.findByIdAndOwnerId(vehicleId, targetOwnerId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Vehicle not found"));
        BigDecimal currentBalance = vehicle.getFastagBalance() != null
                ? vehicle.getFastagBalance()
                : BigDecimal.ZERO;
        vehicle.setFastagBalance(currentBalance.add(req.amount()));
        Vehicle saved = vehicleRepository.save(vehicle);
        realtimeEventService.publishToOwner(targetOwnerId, "vehicle.updated", saved);
        return saved;
    }

    @GetMapping("/drivers")
    public List<User> listDrivers(
            @AuthenticationPrincipal AuthenticatedUser user,
            @RequestParam(required = false) Long ownerId
    ) {
        return userRepository.findAllByOwnerIdAndRole(resolveOwnerId(user, ownerId), Role.DRIVER);
    }

    @DeleteMapping("/drivers/{driverId}")
    @Transactional
    public ResponseEntity<DeleteResponse> deleteDriver(
            @AuthenticationPrincipal AuthenticatedUser user,
            @PathVariable Long driverId,
            @RequestParam(required = false) Long ownerId
    ) {
        Long targetOwnerId = resolveOwnerId(user, ownerId);
        User driver = userRepository.findById(driverId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Driver not found"));
        if (driver.getRole() != Role.DRIVER || !targetOwnerId.equals(driver.getOwnerId())) {
            throw new AccessDeniedException("Not authorized to delete this driver");
        }
        if (tripRepository.existsByDriverIdAndStatusIn(driverId, List.of("LIVE", "IN_PROGRESS"))) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Driver is currently on a LIVE trip and cannot be deleted."
            );
        }

        tripRepository.detachDriverFromTrips(driverId);
        userRepository.delete(driver);
        realtimeEventService.publishToOwner(targetOwnerId, "driver.deleted", Map.of("driverId", driverId));
        return ResponseEntity.ok(new DeleteResponse("DRIVER", driverId, true, "Driver deleted"));
    }

    @PostMapping("/trips")
    @Transactional
    public Trip createTrip(
            @AuthenticationPrincipal AuthenticatedUser user,
            @RequestParam(required = false) Long ownerId,
            @RequestBody Trip trip
    ) {
        if (trip == null || trip.getVehicleId() == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Trip vehicleId is required");
        }
        Long targetOwnerId = resolveOwnerId(user, ownerId);
        requireActiveSubscription(user, targetOwnerId);

        Vehicle vehicle = vehicleRepository.findByIdAndOwnerId(trip.getVehicleId(), targetOwnerId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Vehicle not found"));

        if (trip.getDriverId() != null) {
            User driver = userRepository.findById(trip.getDriverId())
                    .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Driver not found"));
            if (driver.getRole() != Role.DRIVER || !targetOwnerId.equals(driver.getOwnerId())) {
                throw new AccessDeniedException("Driver does not belong to this owner");
            }
        }

        vehicle.setStatus("LIVE");
        vehicleRepository.save(vehicle);

        trip.setId(null);
        trip.setOwnerId(targetOwnerId);
        trip.setStatus("LIVE");
        Trip saved = tripRepository.save(trip);
        realtimeEventService.publishToOwner(targetOwnerId, "trip.started", saved);
        return saved;
    }

    @RequestMapping(value = "/trips/{tripId}", method = {RequestMethod.PUT, RequestMethod.PATCH})
    @Transactional
    public Trip updateTrip(
            @AuthenticationPrincipal AuthenticatedUser user,
            @PathVariable Long tripId,
            @RequestParam(required = false) Long ownerId,
            @RequestBody UpdateTripRequest req
    ) {
        if (req == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Trip update payload is required");
        }
        Long targetOwnerId = resolveOwnerId(user, ownerId);
        requireActiveSubscription(user, targetOwnerId);

        Trip trip = tripRepository.findById(tripId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Trip not found"));
        if (trip.getOwnerId() == null || !targetOwnerId.equals(trip.getOwnerId())) {
            throw new AccessDeniedException("Not authorized to edit this trip");
        }

        if (req.origin() != null && !req.origin().isBlank()) {
            trip.setOrigin(req.origin().trim());
        }
        if (req.destination() != null && !req.destination().isBlank()) {
            trip.setDestination(req.destination().trim());
        }
        if (req.status() != null && !req.status().isBlank()) {
            trip.setStatus(req.status().trim().toUpperCase(Locale.ROOT));
        }
        if (req.advanceGiven() != null) {
            trip.setAdvanceGiven(req.advanceGiven());
        }

        if (req.vehicleId() != null) {
            Vehicle vehicle = vehicleRepository.findByIdAndOwnerId(req.vehicleId(), targetOwnerId)
                    .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Vehicle not found"));
            trip.setVehicleId(vehicle.getId());
        }
        if (req.driverId() != null) {
            User driver = userRepository.findById(req.driverId())
                    .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Driver not found"));
            if (driver.getRole() != Role.DRIVER || !targetOwnerId.equals(driver.getOwnerId())) {
                throw new AccessDeniedException("Driver does not belong to this owner");
            }
            trip.setDriverId(driver.getId());
        }

        Trip saved = tripRepository.save(trip);
        realtimeEventService.publishToOwner(targetOwnerId, "trip.updated", saved);
        return saved;
    }

    @DeleteMapping("/trips/{tripId}")
    @Transactional
    public ResponseEntity<DeleteResponse> deleteTrip(
            @AuthenticationPrincipal AuthenticatedUser user,
            @PathVariable Long tripId,
            @RequestParam(required = false) Long ownerId
    ) {
        Long targetOwnerId = resolveOwnerId(user, ownerId);
        Trip trip = tripRepository.findById(tripId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Trip not found"));
        if (trip.getOwnerId() == null || !targetOwnerId.equals(trip.getOwnerId())) {
            throw new AccessDeniedException("Not authorized to delete this trip");
        }
        if ("LIVE".equalsIgnoreCase(trip.getStatus())) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Cannot delete a LIVE trip. Mark it COMPLETED or CANCELLED first."
            );
        }

        Long vehicleId = trip.getVehicleId();
        expenseRepository.deleteAllByTripId(tripId);
        tripRepository.delete(trip);

        if (vehicleId != null && !tripRepository.existsByVehicleIdAndStatusIn(vehicleId, List.of("LIVE", "IN_PROGRESS"))) {
            vehicleRepository.findByIdAndOwnerId(vehicleId, targetOwnerId).ifPresent(v -> {
                if ("LIVE".equalsIgnoreCase(v.getStatus())) {
                    v.setStatus("NOT_ASSIGNED");
                    vehicleRepository.save(v);
                }
            });
        }

        realtimeEventService.publishToOwner(targetOwnerId, "trip.deleted", Map.of("tripId", tripId));
        return ResponseEntity.ok(new DeleteResponse("TRIP", tripId, true, "Trip deleted"));
    }

    @GetMapping("/trips/{tripId}")
    @Transactional(readOnly = true)
    public ResponseEntity<OwnerTripDetailsResponse> getTripDetails(
            @AuthenticationPrincipal AuthenticatedUser user,
            @PathVariable Long tripId,
            @RequestParam(required = false) Long ownerId
    ) {
        Long targetOwnerId = resolveOwnerId(user, ownerId);
        Trip trip = tripRepository.findById(tripId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Trip not found"));
        if (trip.getOwnerId() == null || !targetOwnerId.equals(trip.getOwnerId())) {
            throw new AccessDeniedException("Not authorized to view this trip");
        }

        List<Expense> expenses = expenseRepository.findAllByTripIdOrderByCreatedAtDesc(tripId);
        BigDecimal totalExpense = sumExpenses(expenses);
        long pendingReviewCount = expenses.stream()
                .filter(e -> "PENDING_OWNER_APPROVAL".equals(e.getVerificationStatus()))
                .count();

        return ResponseEntity.ok(new OwnerTripDetailsResponse(
                trip,
                totalExpense,
                expenses.size(),
                pendingReviewCount,
                expenses
        ));
    }

    @GetMapping("/trips/{tripId}/expenses")
    @Transactional(readOnly = true)
    public ResponseEntity<OwnerTripExpensesResponse> getTripExpenses(
            @AuthenticationPrincipal AuthenticatedUser user,
            @PathVariable Long tripId,
            @RequestParam(required = false) Long ownerId
    ) {
        Long targetOwnerId = resolveOwnerId(user, ownerId);
        Trip trip = tripRepository.findById(tripId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Trip not found"));
        if (trip.getOwnerId() == null || !targetOwnerId.equals(trip.getOwnerId())) {
            throw new AccessDeniedException("Not authorized to view expenses for this trip");
        }

        List<Expense> expenses = expenseRepository.findAllByTripIdOrderByCreatedAtDesc(tripId);
        BigDecimal totalExpense = sumExpenses(expenses);
        long pendingReviewCount = expenses.stream()
                .filter(e -> "PENDING_OWNER_APPROVAL".equals(e.getVerificationStatus()))
                .count();

        return ResponseEntity.ok(new OwnerTripExpensesResponse(
                tripId,
                totalExpense,
                expenses.size(),
                pendingReviewCount,
                expenses
        ));
    }

    @GetMapping(value = "/trips/{tripId}/summary.pdf", produces = MediaType.APPLICATION_PDF_VALUE)
    @PreAuthorize("hasAnyRole('OWNER', 'SUPER_OWNER')")
    @Transactional(readOnly = true)
    public ResponseEntity<byte[]> downloadTripSummaryPdf(
            @AuthenticationPrincipal AuthenticatedUser user,
            @PathVariable Long tripId,
            @RequestParam(required = false) Long ownerId,
            @RequestParam(value = "revenue", required = false) BigDecimal revenueOverride
    ) {
        Long targetOwnerId = resolveOwnerId(user, ownerId);
        Trip trip = tripRepository.findById(tripId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Trip not found"));

        if (trip.getOwnerId() == null || !targetOwnerId.equals(trip.getOwnerId())) {
            throw new AccessDeniedException("Not authorized to export summary for this trip");
        }

        List<Expense> expenses = expenseRepository.findAllByTripIdOrderByCreatedAtDesc(tripId);
        BigDecimal totalExpense = sumExpenses(expenses);

        BigDecimal revenue = revenueOverride != null
                ? revenueOverride
                : (trip.getFreightAmount() != null ? trip.getFreightAmount() : BigDecimal.ZERO);
        BigDecimal netProfitOrLoss = revenue.subtract(totalExpense);

        byte[] pdfBytes = tripSummaryPdfService.buildPdf(
                trip,
                expenses,
                revenue,
                totalExpense,
                netProfitOrLoss
        );

        return ResponseEntity.ok()
                .contentType(MediaType.APPLICATION_PDF)
                .cacheControl(CacheControl.noStore())
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"trip-" + tripId + "-summary.pdf\"")
                .body(pdfBytes);
    }

    private static BigDecimal sumExpenses(List<Expense> expenses) {
        return expenses.stream()
                .map(Expense::getAmount)
                .filter(Objects::nonNull)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    @GetMapping("/settings/anti-theft")
    public AntiTheftSettings getAntiTheftSettings(
            @AuthenticationPrincipal AuthenticatedUser user,
            @RequestParam(required = false) Long ownerId
    ) {
        Long targetOwnerId = resolveOwnerId(user, ownerId);
        return antiTheftRepository.findByOwnerId(targetOwnerId)
                .orElseGet(() -> antiTheftRepository.save(AntiTheftSettings.builder().ownerId(targetOwnerId).build()));
    }

    @PutMapping("/settings/anti-theft")
    public AntiTheftSettings updateAntiTheftSettings(
            @AuthenticationPrincipal AuthenticatedUser user,
            @RequestParam(required = false) Long ownerId,
            @RequestBody AntiTheftSettings req
    ) {
        if (req == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Anti-theft settings payload is required");
        }
        Long targetOwnerId = resolveOwnerId(user, ownerId);
        requireActiveSubscription(user, targetOwnerId);

        AntiTheftSettings settings = antiTheftRepository.findByOwnerId(targetOwnerId)
                .orElseGet(() -> AntiTheftSettings.builder().ownerId(targetOwnerId).build());
        settings.setDuplicateTollWindowMinutes(req.getDuplicateTollWindowMinutes());
        settings.setLowFastagThreshold(req.getLowFastagThreshold());
        settings.setMileageDropPercent(req.getMileageDropPercent());
        settings.setVoiceFlagThreshold(req.getVoiceFlagThreshold());
        return antiTheftRepository.save(settings);
    }

    @GetMapping("/billing/plans")
    public List<SubscriptionPlan> getPlans() {
        return subscriptionService.getActivePublicPlans();
    }

    @GetMapping("/billing/subscription")
    public ResponseEntity<?> getCurrentSubscription(
            @AuthenticationPrincipal AuthenticatedUser user,
            @RequestParam(required = false) Long ownerId
    ) {
        return subscriptionService.getOwnerSubscription(resolveOwnerId(user, ownerId))
                .<ResponseEntity<?>>map(sub -> ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(sub))
                .orElseGet(() -> ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(Map.of("status", "NONE")));
    }

    @GetMapping("/billing/subscriptions")
    public ResponseEntity<List<OwnerSubscription>> getSubscriptions(
            @AuthenticationPrincipal AuthenticatedUser user,
            @RequestParam(required = false) Long ownerId
    ) {
        Long targetOwnerId = resolveOwnerId(user, ownerId);
        List<OwnerSubscription> history = subscriptionService.getOwnerSubscriptionHistory(targetOwnerId);
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(history);
    }

    @GetMapping("/billing/subscriptions/history")
    public ResponseEntity<List<SubscriptionHistoryDto>> getSubscriptionHistory(
            @AuthenticationPrincipal AuthenticatedUser user,
            @RequestParam(required = false) Long ownerId
    ) {
        Long targetOwnerId = resolveOwnerId(user, ownerId);
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(subscriptionService.getSubscriptionHistory(targetOwnerId));
    }

    @PostMapping("/billing/subscriptions/{subscriptionId}/cancel")
    public ResponseEntity<CancelQueuedPlanResponse> cancelQueuedPlan(
            @AuthenticationPrincipal AuthenticatedUser user,
            @PathVariable Long subscriptionId,
            @RequestParam(required = false) Long ownerId,
            @RequestBody(required = false) CancelQueuedPlanRequest req
    ) {
        Long targetOwnerId = resolveOwnerId(user, ownerId);
        String reason = req != null ? req.reason() : null;
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(subscriptionService.cancelQueuedPlan(targetOwnerId, subscriptionId, reason));
    }

    @GetMapping("/billing/subscriptions/{subscriptionId}/refund")
    public ResponseEntity<RefundStatusDto> getRefundStatus(
            @AuthenticationPrincipal AuthenticatedUser user,
            @PathVariable Long subscriptionId,
            @RequestParam(required = false) Long ownerId
    ) {
        Long targetOwnerId = resolveOwnerId(user, ownerId);
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(subscriptionService.getRefundStatus(targetOwnerId, subscriptionId));
    }

    @GetMapping("/billing/coupons")
    public ResponseEntity<List<PublicCouponResponse>> getAvailableCoupons(
            @AuthenticationPrincipal AuthenticatedUser user,
            @RequestParam(required = false) Long ownerId
    ) {
        Long targetOwnerId = resolveOwnerId(user, ownerId);
        List<PublicCouponResponse> coupons = subscriptionService.getAvailableCouponsForOwner(targetOwnerId).stream()
                .map(PublicCouponResponse::from)
                .filter(c -> c.remainingCount() == null || c.remainingCount() > 0)
                .toList();

        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(coupons);
    }

    @PostMapping("/billing/apply-coupon")
    public ResponseEntity<?> applyCoupon(
            @AuthenticationPrincipal AuthenticatedUser user,
            @RequestParam(required = false) Long ownerId,
            @RequestBody ApplyCouponRequest req
    ) {
        if (req == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Coupon request payload is required");
        }
        Long targetOwnerId = resolveOwnerId(user, ownerId);
        BigDecimal payable = subscriptionService.calculateDiscountedAmount(
                req.planId(), req.billingCycle(), req.couponCode(), targetOwnerId
        );
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("valid", true);
        body.put("payableAmountInr", payable);
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(body);
    }

    @GetMapping("/trips/{id}/location")
    @PreAuthorize("hasAnyRole('OWNER', 'SUPER_OWNER')")
    public ResponseEntity<TripLocationResponse> getTripLocation(
            @AuthenticationPrincipal AuthenticatedUser user,
            @PathVariable Long id
    ) {
        if (user == null) {
            throw new AccessDeniedException("Unauthenticated");
        }
        TripLocationResponse body = liveTrackingService.getLatestTripLocation(user, id);
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .header("Pragma", "no-cache")
                .body(body);
    }

    @PostMapping("/billing/checkout")
    public ResponseEntity<?> createCheckoutOrder(
            @AuthenticationPrincipal AuthenticatedUser user,
            @RequestParam(required = false) Long ownerId,
            @RequestBody ApplyCouponRequest req
    ) {
        if (req == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Checkout request payload is required");
        }
        Long targetOwnerId = resolveOwnerId(user, ownerId);
        BigDecimal payable = subscriptionService.calculateDiscountedAmount(
                req.planId(), req.billingCycle(), req.couponCode(), targetOwnerId
        );
        PaymentTransaction tx = razorpayBillingService.createOrderForTransaction(
                targetOwnerId, req.planId(), req.billingCycle(), req.couponCode(), payable
        );
        boolean willQueue = subscriptionService.hasActiveSubscription(targetOwnerId);
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("gatewayKeyId", razorpayBillingService.getKeyId());
        body.put("orderId", tx.getGatewayOrderId());
        body.put("amountInr", tx.getAmountInr());
        body.put("currency", "INR");
        body.put("status", tx.getStatus());
        body.put("queued", willQueue);
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(body);
    }

    @PostMapping("/billing/verify")
    public ResponseEntity<?> verifyCheckoutPayment(
            @AuthenticationPrincipal AuthenticatedUser user,
            @RequestParam(required = false) Long ownerId,
            @RequestBody VerifyPaymentRequest req
    ) {
        if (req == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Payment verification payload is required");
        }
        try {
            PaymentTransaction tx = razorpayBillingService.verifyAndActivateCheckout(
                    resolveOwnerId(user, ownerId),
                    req.razorpayOrderId(),
                    req.razorpayPaymentId(),
                    req.razorpaySignature()
            );
            Map<String, Object> body = new LinkedHashMap<>();
            body.put("orderId", tx.getGatewayOrderId());
            body.put("paymentId", tx.getGatewayPaymentId());
            body.put("amountInr", tx.getAmountInr());
            body.put("status", tx.getStatus());
            return ResponseEntity.ok()
                    .cacheControl(CacheControl.noStore())
                    .body(body);
        } catch (SecurityException e) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                    .cacheControl(CacheControl.noStore())
                    .body(Map.of("error", e.getMessage()));
        }
    }
}
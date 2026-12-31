package com.fleetledger.controller;

import com.fleetledger.dto.BillingDtos.RefundStatusDto;
import com.fleetledger.dto.BillingDtos.SubscriptionHistoryDto;
import com.fleetledger.model.Coupon;
import com.fleetledger.model.DeleteResponse;
import com.fleetledger.model.MediaAsset;
import com.fleetledger.model.OwnerSubscription;
import com.fleetledger.model.Role;
import com.fleetledger.model.SubscriptionPlan;
import com.fleetledger.model.SubscriptionStatus;
import com.fleetledger.model.User;
import com.fleetledger.model.Vehicle;
import com.fleetledger.repository.ExpenseRepository;
import com.fleetledger.repository.MediaAssetRepository;
import com.fleetledger.repository.OwnerSubscriptionRepository;
import com.fleetledger.repository.TripRepository;
import com.fleetledger.repository.UserRepository;
import com.fleetledger.repository.VehicleRepository;
import com.fleetledger.security.AuthenticatedUser;
import com.fleetledger.service.FileStorageService;
import com.fleetledger.service.RealtimeEventService;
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
import org.springframework.web.bind.annotation.DeleteMapping;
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
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Slf4j
@RestController
@RequestMapping("/api/super-admin")
@PreAuthorize("hasRole('SUPER_OWNER')")
@RequiredArgsConstructor
public class SuperAdminController {

    private final SubscriptionAndCouponService subscriptionService;
    private final RealtimeEventService realtimeEventService;
    private final FileStorageService fileStorageService;
    private final UserRepository userRepository;
    private final VehicleRepository vehicleRepository;
    private final TripRepository tripRepository;
    private final ExpenseRepository expenseRepository;
    private final MediaAssetRepository mediaAssetRepository;
    private final OwnerSubscriptionRepository subscriptionRepository;

    public record GrantSubscriptionRequest(
            Long ownerId, Long planId, String billingCycle, int daysValid,
            SubscriptionStatus status, BigDecimal customPriceInr, String adminNote
    ) {}

    public record ExtendRequest(int days, String adminNote) {}
    public record CancelRequest(String reason) {}
    public record UpdateUserRequest(String name, String phone, Boolean active, Long ownerId) {}
    public record AdminUserResponse(
            Long id,
            String name,
            String email,
            String phone,
            Role role,
            Long ownerId,
            String photoUrl,
            boolean active
    ) {
        static AdminUserResponse from(User u) {
            return new AdminUserResponse(
                    u.getId(), u.getName(), u.getEmail(), u.getPhone(),
                    u.getRole(), u.getOwnerId(), u.getPhotoUrl(), u.isActive()
            );
        }
    }

    private Long requireAdminId(AuthenticatedUser admin) {
        if (admin == null || admin.id() == null) {
            throw new AccessDeniedException("Unauthenticated");
        }
        return admin.id();
    }

    private void requirePositiveId(Long value, String fieldName) {
        if (value == null || value <= 0) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, fieldName + " must be positive");
        }
    }

    private void cleanupMediaAssets(List<MediaAsset> assets) {
        if (assets == null || assets.isEmpty()) {
            return;
        }
        for (MediaAsset asset : assets) {
            if (asset == null) {
                continue;
            }
            String url = "/api/media/" + asset.getFolder() + "/" + asset.getFilename();
            try {
                fileStorageService.deleteByUrl(url);
            } catch (Exception ex) {
                log.warn("Failed cleaning up media asset {} during super-admin delete: {}", url, ex.getMessage());
            }
        }
    }

    @GetMapping("/users/{userId}")
    public AdminUserResponse getUser(@PathVariable Long userId) {
        requirePositiveId(userId, "userId");
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "User not found"));
        return AdminUserResponse.from(user);
    }

    @PutMapping("/users/{userId}")
    @Transactional
    public AdminUserResponse updateUser(
            @AuthenticationPrincipal AuthenticatedUser admin,
            @PathVariable Long userId,
            @RequestBody UpdateUserRequest req
    ) {
        Long adminId = requireAdminId(admin);
        requirePositiveId(userId, "userId");
        if (req == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "User update payload is required");
        }
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "User not found"));

        if (req.name() != null && !req.name().isBlank()) {
            user.setName(req.name().trim());
        }
        if (req.phone() != null) {
            String trimmedPhone = req.phone().trim();
            user.setPhone(trimmedPhone.isEmpty() ? null : trimmedPhone);
        }
        if (req.active() != null) {
            user.setActive(req.active());
        }
        if (req.ownerId() != null && user.getRole() == Role.DRIVER) {
            requirePositiveId(req.ownerId(), "ownerId");
            user.setOwnerId(req.ownerId());
        }

        User saved = userRepository.save(user);
        log.info("AUDIT super_owner={} updated user={}", adminId, userId);
        return AdminUserResponse.from(saved);
    }

    @PostMapping(value = "/users/{userId}/photo", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @Transactional
    public ResponseEntity<?> uploadUserPhoto(
            @AuthenticationPrincipal AuthenticatedUser admin,
            @PathVariable Long userId,
            @RequestParam("file") MultipartFile file
    ) {
        Long adminId = requireAdminId(admin);
        requirePositiveId(userId, "userId");
        if (file == null || file.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Photo file is required");
        }

        User user = userRepository.findById(userId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "User not found"));

        String previousUrl = user.getPhotoUrl();
        Long targetDriverId = (user.getRole() == Role.DRIVER) ? user.getId() : null;
        String url = fileStorageService.storePhotoForUser(file, "profiles", admin, targetDriverId);
        user.setPhotoUrl(url);
        userRepository.save(user);

        if (previousUrl != null && !previousUrl.isBlank() && !previousUrl.equals(url)) {
            try {
                fileStorageService.deleteByUrl(previousUrl);
            } catch (Exception ex) {
                log.warn("Failed cleaning up old user photo {} for user={}: {}", previousUrl, userId, ex.getMessage());
            }
        }

        log.info("AUDIT super_owner={} updated photo for user={}", adminId, userId);
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(Map.of("photoUrl", url));
    }

    @GetMapping("/dashboard/realtime")
    public Map<String, Object> getDashboardSnapshot() {
        Map<String, Object> snapshot = new LinkedHashMap<>();
        snapshot.put("totalOwners", userRepository.countByRole(Role.OWNER));
        snapshot.put("totalDrivers", userRepository.countByRole(Role.DRIVER));
        snapshot.put("totalVehicles", vehicleRepository.count());
        snapshot.put("liveTrips", tripRepository.countByStatus("LIVE"));
        snapshot.put("activeSubscriptions", subscriptionRepository.countByStatus(SubscriptionStatus.ACTIVE));
        snapshot.put("trialSubscriptions", subscriptionRepository.countByStatus(SubscriptionStatus.TRIAL));
        snapshot.put("streamEndpoint", "/api/super-admin/stream/realtime");
        return snapshot;
    }

    @GetMapping(value = "/stream/realtime", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter streamRealtime() {
        return realtimeEventService.subscribeSuperOwner();
    }

    @GetMapping("/owners")
    public List<User> listOwners() {
        return userRepository.findAllByRole(Role.OWNER);
    }

    @DeleteMapping("/owners/{ownerId}")
    @Transactional
    public ResponseEntity<DeleteResponse> deleteOwner(
            @AuthenticationPrincipal AuthenticatedUser admin,
            @PathVariable Long ownerId,
            @RequestParam(defaultValue = "false") boolean cascade
    ) {
        Long adminId = requireAdminId(admin);
        requirePositiveId(ownerId, "ownerId");

        User owner = userRepository.findById(ownerId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Owner not found"));
        if (owner.getRole() != Role.OWNER) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "User is not an OWNER");
        }

        boolean hasLiveTrips = tripRepository.existsByOwnerIdAndStatusIn(ownerId, List.of("LIVE", "IN_PROGRESS"));
        if (hasLiveTrips) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Owner has an active LIVE trip. End it before deleting."
            );
        }

        boolean hasDrivers = userRepository.existsByOwnerIdAndRole(ownerId, Role.DRIVER);
        boolean hasVehicles = vehicleRepository.existsByOwnerId(ownerId);
        boolean hasTrips = tripRepository.existsByOwnerId(ownerId);

        if (!cascade && (hasDrivers || hasVehicles || hasTrips)) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Owner still has drivers, vehicles, or trips. Pass ?cascade=true to purge them."
            );
        }

        if (cascade) {
            List<MediaAsset> ownerAssets = mediaAssetRepository.findAllByOwnerId(ownerId);
            expenseRepository.deleteAllByOwnerId(ownerId);
            tripRepository.deleteAllByOwnerId(ownerId);
            vehicleRepository.deleteAllByOwnerId(ownerId);
            userRepository.deleteAllByOwnerIdAndRole(ownerId, Role.DRIVER);
            mediaAssetRepository.deleteAllByOwnerId(ownerId);
            cleanupMediaAssets(ownerAssets);
        }

        userRepository.delete(owner);
        log.info("AUDIT super_owner={} deleted owner={} cascade={}", adminId, ownerId, cascade);
        realtimeEventService.publishToOwner(ownerId, "owner.deleted", Map.of("ownerId", ownerId));
        return ResponseEntity.ok(new DeleteResponse("OWNER", ownerId, true, "Owner deleted successfully"));
    }

    @GetMapping("/drivers")
    public List<User> listDrivers() {
        return userRepository.findAllByRole(Role.DRIVER);
    }

    @DeleteMapping("/drivers/{driverId}")
    @Transactional
    public ResponseEntity<DeleteResponse> deleteDriver(
            @AuthenticationPrincipal AuthenticatedUser admin,
            @PathVariable Long driverId
    ) {
        Long adminId = requireAdminId(admin);
        requirePositiveId(driverId, "driverId");

        User driver = userRepository.findById(driverId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Driver not found"));
        if (driver.getRole() != Role.DRIVER) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "User is not a DRIVER");
        }

        if (tripRepository.existsByDriverIdAndStatusIn(driverId, List.of("LIVE", "IN_PROGRESS"))) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Driver is currently on a LIVE trip and cannot be deleted."
            );
        }

        Long ownerId = driver.getOwnerId();
        List<MediaAsset> driverAssets = mediaAssetRepository.findAllByDriverId(driverId);
        tripRepository.detachDriverFromTrips(driverId);
        userRepository.delete(driver);
        mediaAssetRepository.deleteAllByDriverId(driverId);
        cleanupMediaAssets(driverAssets);

        log.info("AUDIT super_owner={} deleted driver={} owner={}", adminId, driverId, ownerId);
        if (ownerId != null) {
            realtimeEventService.publishToOwner(ownerId, "driver.deleted", Map.of("driverId", driverId));
        }
        return ResponseEntity.ok(new DeleteResponse("DRIVER", driverId, true, "Driver deleted successfully"));
    }

    @DeleteMapping("/vehicles/{vehicleId}")
    @Transactional
    public ResponseEntity<DeleteResponse> deleteVehicle(
            @AuthenticationPrincipal AuthenticatedUser admin,
            @PathVariable Long vehicleId
    ) {
        Long adminId = requireAdminId(admin);
        requirePositiveId(vehicleId, "vehicleId");

        Vehicle vehicle = vehicleRepository.findById(vehicleId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Vehicle not found"));

        if ("LIVE".equalsIgnoreCase(vehicle.getStatus())
                || tripRepository.existsByVehicleIdAndStatusIn(vehicleId, List.of("LIVE", "IN_PROGRESS"))) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Vehicle has an active LIVE trip and cannot be deleted."
            );
        }

        Long ownerId = vehicle.getOwnerId();
        String photoUrl = vehicle.getPhotoUrl();
        tripRepository.detachVehicleFromTrips(vehicleId);
        vehicleRepository.delete(vehicle);
        if (photoUrl != null && !photoUrl.isBlank()) {
            try {
                fileStorageService.deleteByUrl(photoUrl);
            } catch (Exception ex) {
                log.warn("Failed cleaning up vehicle photo {} during super-admin delete: {}", photoUrl, ex.getMessage());
            }
        }

        log.info("AUDIT super_owner={} deleted vehicle={} owner={}", adminId, vehicleId, ownerId);
        if (ownerId != null) {
            realtimeEventService.publishToOwner(ownerId, "vehicle.deleted", Map.of("vehicleId", vehicleId));
        }
        return ResponseEntity.ok(new DeleteResponse("VEHICLE", vehicleId, true, "Vehicle deleted successfully"));
    }

    @GetMapping("/plans")
    public List<SubscriptionPlan> listPlans() {
        return subscriptionService.getAllPlans();
    }

    @PostMapping("/plans")
    public SubscriptionPlan createPlan(
            @AuthenticationPrincipal AuthenticatedUser admin,
            @RequestBody SubscriptionPlan plan
    ) {
        Long adminId = requireAdminId(admin);
        if (plan == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Plan payload is required");
        }
        SubscriptionPlan saved = subscriptionService.upsertPlan(adminId, null, plan);
        log.info("AUDIT super_owner={} created plan={}", adminId, saved.getId());
        return saved;
    }

    @PutMapping("/plans/{planId}")
    public SubscriptionPlan updatePlan(
            @AuthenticationPrincipal AuthenticatedUser admin,
            @PathVariable Long planId,
            @RequestBody SubscriptionPlan plan
    ) {
        Long adminId = requireAdminId(admin);
        requirePositiveId(planId, "planId");
        if (plan == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Plan payload is required");
        }
        SubscriptionPlan saved = subscriptionService.upsertPlan(adminId, planId, plan);
        log.info("AUDIT super_owner={} updated plan={}", adminId, planId);
        return saved;
    }

    @DeleteMapping("/plans/{planId}")
    public ResponseEntity<?> deletePlan(
            @AuthenticationPrincipal AuthenticatedUser admin,
            @PathVariable Long planId
    ) {
        Long adminId = requireAdminId(admin);
        requirePositiveId(planId, "planId");
        subscriptionService.deletePlan(planId);
        log.info("AUDIT super_owner={} deleted plan={}", adminId, planId);
        return ResponseEntity.ok(Map.of(
                "deleted", true,
                "planId", planId,
                "message", "Plan deleted successfully"
        ));
    }

    @GetMapping("/coupons")
    public List<Coupon> listCoupons() {
        return subscriptionService.getAllCoupons();
    }

    @PostMapping("/coupons")
    public Coupon createCoupon(
            @AuthenticationPrincipal AuthenticatedUser admin,
            @RequestBody Coupon coupon
    ) {
        Long adminId = requireAdminId(admin);
        if (coupon == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Coupon payload is required");
        }
        Coupon saved = subscriptionService.createCoupon(adminId, coupon);
        log.info("AUDIT super_owner={} created coupon={}", adminId, saved.getCode());
        return saved;
    }

    @PutMapping("/coupons/{couponId}")
    public ResponseEntity<Coupon> updateCoupon(
            @AuthenticationPrincipal AuthenticatedUser admin,
            @PathVariable Long couponId,
            @RequestBody SubscriptionAndCouponService.CouponUpdateRequest req
    ) {
        Long adminId = requireAdminId(admin);
        requirePositiveId(couponId, "couponId");
        if (req == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Coupon update payload is required");
        }
        Coupon saved = subscriptionService.updateCoupon(couponId, req);
        log.info("AUDIT super_owner={} updated coupon={}", adminId, couponId);
        return ResponseEntity.ok(saved);
    }

    @PutMapping("/coupons/{couponId}/toggle")
    public Coupon toggleCoupon(
            @AuthenticationPrincipal AuthenticatedUser admin,
            @PathVariable Long couponId
    ) {
        Long adminId = requireAdminId(admin);
        requirePositiveId(couponId, "couponId");
        Coupon saved = subscriptionService.toggleCoupon(couponId);
        log.info("AUDIT super_owner={} toggled coupon={} active={}", adminId, couponId, saved.isActive());
        return saved;
    }

    @DeleteMapping("/coupons/{couponId}")
    public ResponseEntity<?> deleteCoupon(
            @AuthenticationPrincipal AuthenticatedUser admin,
            @PathVariable Long couponId
    ) {
        Long adminId = requireAdminId(admin);
        requirePositiveId(couponId, "couponId");
        subscriptionService.deleteCoupon(couponId);
        log.info("AUDIT super_owner={} deleted coupon={}", adminId, couponId);
        return ResponseEntity.ok(Map.of(
                "deleted", true,
                "couponId", couponId,
                "message", "Coupon deleted successfully"
        ));
    }

    @PostMapping("/subscriptions/grant")
    public OwnerSubscription grantSubscription(
            @AuthenticationPrincipal AuthenticatedUser admin,
            @RequestBody GrantSubscriptionRequest req
    ) {
        Long adminId = requireAdminId(admin);
        if (req == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Grant subscription payload is required");
        }
        requirePositiveId(req.ownerId(), "ownerId");
        requirePositiveId(req.planId(), "planId");
        if (req.daysValid() <= 0) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "daysValid must be positive");
        }
        String note = (req.adminNote() != null && !req.adminNote().isBlank())
                ? req.adminNote().trim() + " [by super_owner=" + adminId + "]"
                : "Granted by super_owner=" + adminId;
        OwnerSubscription saved = subscriptionService.grantOrUpdateSubscription(
                req.ownerId(), req.planId(), req.billingCycle(), req.daysValid(),
                req.status(), req.customPriceInr(), note
        );
        log.info("AUDIT super_owner={} granted plan={} to owner={} days={}", adminId, req.planId(), req.ownerId(), req.daysValid());
        return saved;
    }

    @PutMapping("/subscriptions/{ownerId}")
    public ResponseEntity<OwnerSubscription> updateSubscription(
            @AuthenticationPrincipal AuthenticatedUser admin,
            @PathVariable Long ownerId,
            @RequestBody SubscriptionAndCouponService.SubscriptionUpdateRequest req
    ) {
        Long adminId = requireAdminId(admin);
        requirePositiveId(ownerId, "ownerId");
        if (req == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Subscription update payload is required");
        }
        OwnerSubscription saved = subscriptionService.updateSubscription(ownerId, req);
        log.info("AUDIT super_owner={} updated subscription for owner={}", adminId, ownerId);
        return ResponseEntity.ok(saved);
    }

    @PutMapping("/subscriptions/{ownerId}/extend")
    public OwnerSubscription extendSubscription(
            @AuthenticationPrincipal AuthenticatedUser admin,
            @PathVariable Long ownerId,
            @RequestBody ExtendRequest req
    ) {
        Long adminId = requireAdminId(admin);
        requirePositiveId(ownerId, "ownerId");
        if (req == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Extend request payload is required");
        }
        if (req.days() <= 0) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "days must be positive");
        }
        String note = (req.adminNote() != null && !req.adminNote().isBlank())
                ? req.adminNote().trim() + " [by super_owner=" + adminId + "]"
                : "Extended by super_owner=" + adminId;
        OwnerSubscription saved = subscriptionService.extendDays(ownerId, req.days(), note);
        log.info("AUDIT super_owner={} extended subscription for owner={} days={}", adminId, ownerId, req.days());
        return saved;
    }

    @PutMapping("/subscriptions/{ownerId}/cancel")
    public OwnerSubscription cancelSubscription(
            @AuthenticationPrincipal AuthenticatedUser admin,
            @PathVariable Long ownerId,
            @RequestBody(required = false) CancelRequest req
    ) {
        Long adminId = requireAdminId(admin);
        requirePositiveId(ownerId, "ownerId");
        String reason = (req != null && req.reason() != null && !req.reason().isBlank())
                ? req.reason().trim() + " [by super_owner=" + adminId + "]"
                : "Cancelled by super_owner=" + adminId;
        OwnerSubscription saved = subscriptionService.cancelSubscription(ownerId, reason);
        log.info("AUDIT super_owner={} cancelled subscription for owner={}", adminId, ownerId);
        return saved;
    }

    @GetMapping("/subscriptions/{ownerId}")
    public ResponseEntity<OwnerSubscription> getSubscription(@PathVariable Long ownerId) {
        requirePositiveId(ownerId, "ownerId");
        return subscriptionService.getOwnerSubscription(ownerId)
                .map(ResponseEntity::ok)
                .orElseGet(() -> ResponseEntity.notFound().build());
    }

    @GetMapping("/subscriptions/{ownerId}/history")
    public ResponseEntity<List<SubscriptionHistoryDto>> getOwnerSubscriptionHistory(
            @PathVariable Long ownerId
    ) {
        requirePositiveId(ownerId, "ownerId");
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(subscriptionService.getSubscriptionHistory(ownerId));
    }

    @GetMapping("/subscriptions/{ownerId}/refunds")
    public ResponseEntity<List<RefundStatusDto>> getOwnerRefunds(
            @PathVariable Long ownerId
    ) {
        requirePositiveId(ownerId, "ownerId");
        List<OwnerSubscription> history = subscriptionService.getOwnerSubscriptionHistory(ownerId);
        List<RefundStatusDto> refunds = new ArrayList<>();
        for (OwnerSubscription sub : history) {
            if (sub != null && sub.getRefundStatus() != null && !"NONE".equalsIgnoreCase(sub.getRefundStatus())) {
                refunds.add(subscriptionService.getRefundStatus(ownerId, sub.getId()));
            }
        }
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(refunds);
    }

    @GetMapping("/owners/{ownerId}/billing-overview")
    public ResponseEntity<?> getOwnerBillingOverview(
            @PathVariable Long ownerId
    ) {
        requirePositiveId(ownerId, "ownerId");
        User owner = userRepository.findById(ownerId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Owner not found"));

        OwnerSubscription current = subscriptionService.getOwnerSubscription(ownerId).orElse(null);
        List<SubscriptionHistoryDto> history = subscriptionService.getSubscriptionHistory(ownerId);

        BigDecimal totalPaid = BigDecimal.ZERO;
        BigDecimal totalRefunded = BigDecimal.ZERO;
        for (SubscriptionHistoryDto row : history) {
            if (row == null) continue;
            if (row.amountPaidInr() != null) {
                totalPaid = totalPaid.add(row.amountPaidInr());
            }
            if ("REFUNDED".equalsIgnoreCase(row.refundStatus()) && row.refundAmountInr() != null) {
                totalRefunded = totalRefunded.add(row.refundAmountInr());
            }
        }

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("owner", AdminUserResponse.from(owner));
        body.put("currentSubscription", current);
        body.put("history", history);
        body.put("totalPaidInr", totalPaid);
        body.put("totalRefundedInr", totalRefunded);
        body.put("netRevenueInr", totalPaid.subtract(totalRefunded));
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(body);
    }

    @GetMapping("/sales-history")
    public ResponseEntity<?> getSalesHistory(
            @RequestParam(defaultValue = "month") String range
    ) {
        return ResponseEntity.ok(subscriptionService.getSalesHistory(range));
    }
}
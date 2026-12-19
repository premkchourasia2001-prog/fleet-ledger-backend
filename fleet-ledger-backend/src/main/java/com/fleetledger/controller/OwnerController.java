package com.fleetledger.controller;

import com.fleetledger.model.*;
import com.fleetledger.repository.*;
import com.fleetledger.security.AuthenticatedUser;
import com.fleetledger.service.FileStorageService;
import com.fleetledger.service.RealtimeEventService;
import com.fleetledger.service.SubscriptionAndCouponService;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@RestController
@RequestMapping("/api/owner")
@PreAuthorize("hasAnyRole('OWNER', 'SUPER_OWNER')")
@RequiredArgsConstructor
public class OwnerController {

    private final VehicleRepository vehicleRepository;
    private final UserRepository userRepository;
    private final TripRepository tripRepository;
    private final ExpenseRepository expenseRepository;
    private final AntiTheftSettingsRepository antiTheftRepository;
    private final PaymentTransactionRepository paymentTransactionRepository;
    private final SubscriptionAndCouponService subscriptionService;
    private final RealtimeEventService realtimeEventService;
    private final FileStorageService fileStorageService;

    @Value("${app.razorpay.key-id}")
    private String razorpayKeyId;

    public record ApplyCouponRequest(Long planId, String billingCycle, String couponCode) {}
    public record RechargeRequest(BigDecimal amount) {}

    private Long resolveOwnerId(AuthenticatedUser user, Long overrideOwnerId) {
        if (user.role() == Role.SUPER_OWNER && overrideOwnerId != null) {
            return overrideOwnerId;
        }
        return user.id();
    }

    @GetMapping("/dashboard/realtime")
    public Map<String, Object> getDashboard(
            @AuthenticationPrincipal AuthenticatedUser user,
            @RequestParam(required = false) Long ownerId
    ) {
        Long targetOwnerId = resolveOwnerId(user, ownerId);
        return Map.of(
                "vehicles", vehicleRepository.findAllByOwnerId(targetOwnerId),
                "liveTrips", tripRepository.findAllByOwnerIdAndStatus(targetOwnerId, "LIVE"),
                "flaggedExpensesCount", expenseRepository.countByOwnerIdAndFlaggedForReviewTrue(targetOwnerId),
                "streamEndpoint", "/api/owner/stream/realtime"
        );
    }

    @GetMapping(value = "/stream/realtime", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter streamRealtime(
            @AuthenticationPrincipal AuthenticatedUser user,
            @RequestParam(required = false) Long ownerId
    ) {
        return realtimeEventService.subscribeOwner(resolveOwnerId(user, ownerId));
    }

    @GetMapping("/vehicles")
    public List<Vehicle> listVehicles(
            @AuthenticationPrincipal AuthenticatedUser user,
            @RequestParam(required = false) Long ownerId
    ) {
        return vehicleRepository.findAllByOwnerId(resolveOwnerId(user, ownerId));
    }

    @PostMapping("/vehicles")
    public Vehicle addVehicle(
            @AuthenticationPrincipal AuthenticatedUser user,
            @RequestParam(required = false) Long ownerId,
            @RequestBody Vehicle vehicle
    ) {
        vehicle.setId(null);
        vehicle.setOwnerId(resolveOwnerId(user, ownerId));
        return vehicleRepository.save(vehicle);
    }

    @PostMapping("/vehicles/{vehicleId}/photo")
    public Map<String, String> uploadVehiclePhoto(
            @AuthenticationPrincipal AuthenticatedUser user,
            @PathVariable Long vehicleId,
            @RequestParam(required = false) Long ownerId,
            @RequestParam("file") MultipartFile file
    ) {
        Long targetOwnerId = resolveOwnerId(user, ownerId);
        Vehicle vehicle = vehicleRepository.findByIdAndOwnerId(vehicleId, targetOwnerId)
                .orElseThrow(() -> new IllegalArgumentException("Vehicle not found"));
        String url = fileStorageService.storePhoto(file, "vehicles");
        vehicle.setPhotoUrl(url);
        vehicleRepository.save(vehicle);
        return Map.of("photoUrl", url);
    }

    @PostMapping("/vehicles/{vehicleId}/fastag-recharge")
    public Vehicle rechargeFastag(
            @AuthenticationPrincipal AuthenticatedUser user,
            @PathVariable Long vehicleId,
            @RequestParam(required = false) Long ownerId,
            @RequestBody RechargeRequest req
    ) {
        if (req.amount() == null || req.amount().compareTo(BigDecimal.ZERO) <= 0) {
            throw new IllegalArgumentException("Recharge amount must be positive");
        }
        Vehicle vehicle = vehicleRepository.findByIdAndOwnerId(vehicleId, resolveOwnerId(user, ownerId))
                .orElseThrow(() -> new IllegalArgumentException("Vehicle not found"));
        vehicle.setFastagBalance(vehicle.getFastagBalance().add(req.amount()));
        return vehicleRepository.save(vehicle);
    }

    @GetMapping("/drivers")
    public List<User> listDrivers(
            @AuthenticationPrincipal AuthenticatedUser user,
            @RequestParam(required = false) Long ownerId
    ) {
        return userRepository.findAllByOwnerIdAndRole(resolveOwnerId(user, ownerId), Role.DRIVER);
    }

    @PostMapping("/trips")
    public Trip createTrip(
            @AuthenticationPrincipal AuthenticatedUser user,
            @RequestParam(required = false) Long ownerId,
            @RequestBody Trip trip
    ) {
        Long targetOwnerId = resolveOwnerId(user, ownerId);
        Vehicle vehicle = vehicleRepository.findByIdAndOwnerId(trip.getVehicleId(), targetOwnerId)
                .orElseThrow(() -> new IllegalArgumentException("Vehicle not found"));
        vehicle.setStatus("LIVE");
        vehicleRepository.save(vehicle);

        trip.setId(null);
        trip.setOwnerId(targetOwnerId);
        trip.setStatus("LIVE");
        Trip saved = tripRepository.save(trip);
        realtimeEventService.publishToOwner(targetOwnerId, "trip.started", saved);
        return saved;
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
        Long targetOwnerId = resolveOwnerId(user, ownerId);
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
                .<ResponseEntity<?>>map(ResponseEntity::ok)
                .orElse(ResponseEntity.ok(Map.of("status", "NONE")));
    }

    @PostMapping("/billing/apply-coupon")
    public Map<String, Object> applyCoupon(
            @AuthenticationPrincipal AuthenticatedUser user,
            @RequestBody ApplyCouponRequest req
    ) {
        BigDecimal payable = subscriptionService.calculateDiscountedAmount(
                req.planId(), req.billingCycle(), req.couponCode(), user.id()
        );
        return Map.of("valid", true, "payableAmountInr", payable);
    }

    @PostMapping("/billing/checkout")
    public Map<String, Object> createCheckoutOrder(
            @AuthenticationPrincipal AuthenticatedUser user,
            @RequestBody ApplyCouponRequest req
    ) {
        BigDecimal payable = subscriptionService.calculateDiscountedAmount(
                req.planId(), req.billingCycle(), req.couponCode(), user.id()
        );
        // Replace stubOrderId with a real Razorpay /v1/orders API call once live keys are configured
        String stubOrderId = "order_" + UUID.randomUUID().toString().replace("-", "").substring(0, 14);
        PaymentTransaction tx = paymentTransactionRepository.save(PaymentTransaction.builder()
                .ownerId(user.id())
                .planId(req.planId())
                .billingCycle(req.billingCycle() != null ? req.billingCycle() : "MONTHLY")
                .couponCode(req.couponCode())
                .amountInr(payable)
                .gatewayOrderId(stubOrderId)
                .status("PENDING")
                .build());

        return Map.of(
                "gatewayKeyId", razorpayKeyId,
                "orderId", tx.getGatewayOrderId(),
                "amountInr", tx.getAmountInr(),
                "currency", "INR",
                "status", tx.getStatus()
        );
    }
}

package com.fleetledger.controller;

import com.fleetledger.model.*;
import com.fleetledger.repository.OwnerSubscriptionRepository;
import com.fleetledger.repository.TripRepository;
import com.fleetledger.repository.UserRepository;
import com.fleetledger.repository.VehicleRepository;
import com.fleetledger.security.AuthenticatedUser;
import com.fleetledger.service.RealtimeEventService;
import com.fleetledger.service.SubscriptionAndCouponService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/super-admin")
@PreAuthorize("hasRole('SUPER_OWNER')")
@RequiredArgsConstructor
public class SuperAdminController {

    private final SubscriptionAndCouponService subscriptionService;
    private final RealtimeEventService realtimeEventService;
    private final UserRepository userRepository;
    private final VehicleRepository vehicleRepository;
    private final TripRepository tripRepository;
    private final OwnerSubscriptionRepository subscriptionRepository;

    public record GrantSubscriptionRequest(
            Long ownerId, Long planId, String billingCycle, int daysValid,
            SubscriptionStatus status, BigDecimal customPriceInr, String adminNote
    ) {}

    public record ExtendRequest(int days, String adminNote) {}
    public record CancelRequest(String reason) {}

    @GetMapping("/dashboard/realtime")
    public Map<String, Object> getDashboardSnapshot() {
        return Map.of(
                "totalOwners", userRepository.countByRole(Role.OWNER),
                "totalDrivers", userRepository.countByRole(Role.DRIVER),
                "totalVehicles", vehicleRepository.count(),
                "liveTrips", tripRepository.countByStatus("LIVE"),
                "activeSubscriptions", subscriptionRepository.countByStatus(SubscriptionStatus.ACTIVE),
                "trialSubscriptions", subscriptionRepository.countByStatus(SubscriptionStatus.TRIAL),
                "streamEndpoint", "/api/super-admin/stream/realtime"
        );
    }

    @GetMapping(value = "/stream/realtime", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter streamRealtime() {
        return realtimeEventService.subscribeSuperOwner();
    }

    @GetMapping("/owners")
    public List<User> listOwners() {
        return userRepository.findAllByRole(Role.OWNER);
    }

    @GetMapping("/drivers")
    public List<User> listDrivers() {
        return userRepository.findAllByRole(Role.DRIVER);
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
        return subscriptionService.upsertPlan(admin.id(), null, plan);
    }

    @PutMapping("/plans/{planId}")
    public SubscriptionPlan updatePlan(
            @AuthenticationPrincipal AuthenticatedUser admin,
            @PathVariable Long planId,
            @RequestBody SubscriptionPlan plan
    ) {
        return subscriptionService.upsertPlan(admin.id(), planId, plan);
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
        return subscriptionService.createCoupon(admin.id(), coupon);
    }

    @PutMapping("/coupons/{couponId}/toggle")
    public Coupon toggleCoupon(@PathVariable Long couponId) {
        return subscriptionService.toggleCoupon(couponId);
    }

    @PostMapping("/subscriptions/grant")
    public OwnerSubscription grantSubscription(@RequestBody GrantSubscriptionRequest req) {
        return subscriptionService.grantOrUpdateSubscription(
                req.ownerId(), req.planId(), req.billingCycle(), req.daysValid(),
                req.status(), req.customPriceInr(), req.adminNote()
        );
    }

    @PutMapping("/subscriptions/{ownerId}/extend")
    public OwnerSubscription extendSubscription(@PathVariable Long ownerId, @RequestBody ExtendRequest req) {
        return subscriptionService.extendDays(ownerId, req.days(), req.adminNote());
    }

    @PutMapping("/subscriptions/{ownerId}/cancel")
    public OwnerSubscription cancelSubscription(
            @PathVariable Long ownerId,
            @RequestBody(required = false) CancelRequest req
    ) {
        return subscriptionService.cancelSubscription(ownerId, req != null ? req.reason() : null);
    }
}

package com.fleetledger.service;

import com.fleetledger.model.*;
import com.fleetledger.repository.CouponRepository;
import com.fleetledger.repository.OwnerSubscriptionRepository;
import com.fleetledger.repository.SubscriptionPlanRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Optional;

@Service
@RequiredArgsConstructor
public class SubscriptionAndCouponService {

    private final SubscriptionPlanRepository planRepository;
    private final CouponRepository couponRepository;
    private final OwnerSubscriptionRepository subscriptionRepository;
    private final RealtimeEventService realtimeEventService;

    public List<SubscriptionPlan> getActivePublicPlans() {
        return planRepository.findAllByActiveTrueOrderBySortOrderAsc().stream()
                .filter(SubscriptionPlan::isPublicPlan)
                .toList();
    }

    public List<SubscriptionPlan> getAllPlans() {
        return planRepository.findAll();
    }

    public List<Coupon> getAllCoupons() {
        return couponRepository.findAll();
    }

    public Optional<OwnerSubscription> getOwnerSubscription(Long ownerId) {
        return subscriptionRepository.findByOwnerId(ownerId);
    }

    @Transactional
    public OwnerSubscription startTrialForNewOwner(Long ownerId) {
        SubscriptionPlan trialPlan = planRepository.findByPlanCodeIgnoreCase("TRIAL")
                .orElseThrow(() -> new IllegalStateException("TRIAL plan is not configured"));
        Instant now = Instant.now();
        int days = trialPlan.getTrialDays() > 0 ? trialPlan.getTrialDays() : 14;
        return subscriptionRepository.save(OwnerSubscription.builder()
                .ownerId(ownerId)
                .plan(trialPlan)
                .status(SubscriptionStatus.TRIAL)
                .billingCycle("TRIAL")
                .lockedPriceInr(BigDecimal.ZERO)
                .startedAt(now)
                .validUntil(now.plus(days, ChronoUnit.DAYS))
                .build());
    }

    @Transactional
    public SubscriptionPlan upsertPlan(Long superOwnerId, Long planId, SubscriptionPlan input) {
        SubscriptionPlan plan = (planId != null)
                ? planRepository.findById(planId).orElseThrow(() -> new IllegalArgumentException("Plan not found: " + planId))
                : SubscriptionPlan.builder().planCode(input.getPlanCode().trim().toUpperCase()).build();

        if (input.getPlanCode() != null && !input.getPlanCode().isBlank()) {
            plan.setPlanCode(input.getPlanCode().trim().toUpperCase());
        }
        if (input.getDisplayName() != null && !input.getDisplayName().isBlank()) {
            plan.setDisplayName(input.getDisplayName().trim());
        }
        if (input.getDescription() != null) {
            plan.setDescription(input.getDescription());
        }
        if (input.getMaxVehicles() != null) {
            plan.setMaxVehicles(input.getMaxVehicles());
        }
        if (input.getMonthlyPriceInr() != null && input.getMonthlyPriceInr().compareTo(BigDecimal.ZERO) >= 0) {
            plan.setMonthlyPriceInr(input.getMonthlyPriceInr());
        }
        if (input.getAnnualPriceInr() != null && input.getAnnualPriceInr().compareTo(BigDecimal.ZERO) >= 0) {
            plan.setAnnualPriceInr(input.getAnnualPriceInr());
        }
        if (input.getTrialDays() != null && input.getTrialDays() >= 0) {
            plan.setTrialDays(input.getTrialDays());
        }
        plan.setActive(input.isActive());
        plan.setPublicPlan(input.isPublicPlan());
        if (input.getSortOrder() != null) {
            plan.setSortOrder(input.getSortOrder());
        }
        plan.setUpdatedBySuperAdminId(superOwnerId);
        plan.setUpdatedAt(Instant.now());

        SubscriptionPlan saved = planRepository.save(plan);
        realtimeEventService.publishToSuperOwner("plan.updated", saved);
        return saved;
    }

    @Transactional
    public Coupon createCoupon(Long superOwnerId, Coupon req) {
        if (req.getDiscountPercent() == null
                || req.getDiscountPercent().compareTo(BigDecimal.ZERO) <= 0
                || req.getDiscountPercent().compareTo(BigDecimal.valueOf(100)) > 0) {
            throw new IllegalArgumentException("discountPercent must be between 0.01 and 100");
        }
        if (req.getValidFrom() == null || req.getValidUntil() == null || req.getValidUntil().isBefore(req.getValidFrom())) {
            throw new IllegalArgumentException("validUntil must be after validFrom");
        }
        Coupon coupon = Coupon.builder()
                .code(req.getCode().trim().toUpperCase())
                .discountPercent(req.getDiscountPercent())
                .maxDiscountAmountInr(req.getMaxDiscountAmountInr())
                .targetOwnerId(req.getTargetOwnerId())
                .validFrom(req.getValidFrom())
                .validUntil(req.getValidUntil())
                .maxTotalUses(req.getMaxTotalUses() != null && req.getMaxTotalUses() > 0 ? req.getMaxTotalUses() : 100)
                .usedCount(0)
                .active(true)
                .createdBySuperAdminId(superOwnerId)
                .createdAt(Instant.now())
                .build();

        Coupon saved = couponRepository.save(coupon);
        realtimeEventService.publishToSuperOwner("coupon.created", saved);
        return saved;
    }

    @Transactional
    public Coupon toggleCoupon(Long couponId) {
        Coupon coupon = couponRepository.findById(couponId)
                .orElseThrow(() -> new IllegalArgumentException("Coupon not found"));
        coupon.setActive(!coupon.isActive());
        return couponRepository.save(coupon);
    }

    public BigDecimal calculateDiscountedAmount(Long planId, String billingCycle, String couponCode, Long ownerId) {
        SubscriptionPlan plan = planRepository.findById(planId)
                .orElseThrow(() -> new IllegalArgumentException("Invalid subscription plan"));
        if (!plan.isActive()) {
            throw new IllegalStateException("Selected plan is not active");
        }

        BigDecimal baseAmount = "ANNUAL".equalsIgnoreCase(billingCycle)
                ? plan.getAnnualPriceInr()
                : plan.getMonthlyPriceInr();

        if (couponCode == null || couponCode.isBlank()) {
            return baseAmount.setScale(2, RoundingMode.HALF_UP);
        }

        Coupon coupon = couponRepository.findByCodeIgnoreCase(couponCode.trim())
                .orElseThrow(() -> new IllegalArgumentException("Invalid coupon code"));

        Instant now = Instant.now();
        if (!coupon.isActive() || now.isBefore(coupon.getValidFrom()) || now.isAfter(coupon.getValidUntil())) {
            throw new IllegalArgumentException("Coupon is inactive or expired");
        }
        if (coupon.getUsedCount() >= coupon.getMaxTotalUses()) {
            throw new IllegalArgumentException("Coupon usage limit reached");
        }
        if (coupon.getTargetOwnerId() != null && !coupon.getTargetOwnerId().equals(ownerId)) {
            throw new IllegalArgumentException("Coupon is restricted to another owner");
        }

        BigDecimal discount = baseAmount
                .multiply(coupon.getDiscountPercent())
                .divide(BigDecimal.valueOf(100), 2, RoundingMode.HALF_UP);

        if (coupon.getMaxDiscountAmountInr() != null && discount.compareTo(coupon.getMaxDiscountAmountInr()) > 0) {
            discount = coupon.getMaxDiscountAmountInr();
        }

        BigDecimal finalAmount = baseAmount.subtract(discount);
        return finalAmount.compareTo(BigDecimal.ZERO) < 0
                ? BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP)
                : finalAmount.setScale(2, RoundingMode.HALF_UP);
    }

    @Transactional
    public void incrementCouponUsage(String couponCode) {
        if (couponCode == null || couponCode.isBlank()) return;
        couponRepository.findByCodeIgnoreCase(couponCode.trim()).ifPresent(c -> {
            c.setUsedCount(c.getUsedCount() + 1);
            couponRepository.save(c);
        });
    }

    @Transactional
    public OwnerSubscription grantOrUpdateSubscription(
            Long ownerId, Long planId, String billingCycle, int daysValid,
            SubscriptionStatus status, BigDecimal customPriceInr, String adminNote
    ) {
        SubscriptionPlan plan = planRepository.findById(planId)
                .orElseThrow(() -> new IllegalArgumentException("Plan not found: " + planId));
        Instant now = Instant.now();
        OwnerSubscription sub = subscriptionRepository.findByOwnerId(ownerId)
                .orElseGet(() -> OwnerSubscription.builder().ownerId(ownerId).startedAt(now).build());

        sub.setPlan(plan);
        sub.setBillingCycle(billingCycle != null ? billingCycle : "MANUAL_GRANT");
        sub.setStatus(status != null ? status : SubscriptionStatus.ACTIVE);
        sub.setLockedPriceInr(customPriceInr != null
                ? customPriceInr
                : ("ANNUAL".equalsIgnoreCase(billingCycle) ? plan.getAnnualPriceInr() : plan.getMonthlyPriceInr()));
        sub.setValidUntil(now.plus(Math.max(1, daysValid), ChronoUnit.DAYS));
        sub.setAdminNote(adminNote);
        sub.setUpdatedAt(now);

        OwnerSubscription saved = subscriptionRepository.save(sub);
        realtimeEventService.publishToOwner(ownerId, "subscription.updated", saved);
        return saved;
    }

    @Transactional
    public OwnerSubscription extendDays(Long ownerId, int extraDays, String adminNote) {
        OwnerSubscription sub = subscriptionRepository.findByOwnerId(ownerId)
                .orElseThrow(() -> new IllegalArgumentException("No subscription found for owner " + ownerId));
        Instant base = sub.getValidUntil() != null && sub.getValidUntil().isAfter(Instant.now())
                ? sub.getValidUntil()
                : Instant.now();
        sub.setValidUntil(base.plus(Math.max(1, extraDays), ChronoUnit.DAYS));
        if (sub.getStatus() == SubscriptionStatus.EXPIRED || sub.getStatus() == SubscriptionStatus.GRACE_PERIOD) {
            sub.setStatus(SubscriptionStatus.ACTIVE);
        }
        if (adminNote != null && !adminNote.isBlank()) {
            sub.setAdminNote(adminNote);
        }
        sub.setUpdatedAt(Instant.now());
        OwnerSubscription saved = subscriptionRepository.save(sub);
        realtimeEventService.publishToOwner(ownerId, "subscription.extended", saved);
        return saved;
    }

    @Transactional
    public OwnerSubscription cancelSubscription(Long ownerId, String reason) {
        OwnerSubscription sub = subscriptionRepository.findByOwnerId(ownerId)
                .orElseThrow(() -> new IllegalArgumentException("No subscription found for owner " + ownerId));
        sub.setStatus(SubscriptionStatus.CANCELLED);
        sub.setAdminNote(reason != null ? reason : "Cancelled by SUPER_OWNER");
        sub.setUpdatedAt(Instant.now());
        OwnerSubscription saved = subscriptionRepository.save(sub);
        realtimeEventService.publishToOwner(ownerId, "subscription.cancelled", saved);
        return saved;
    }
}

package com.fleetledger.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fleetledger.dto.BillingDtos.CancelQueuedPlanResponse;
import com.fleetledger.dto.BillingDtos.RefundStatusDto;
import com.fleetledger.dto.BillingDtos.SubscriptionHistoryDto;
import com.fleetledger.model.Coupon;
import com.fleetledger.model.OwnerSubscription;
import com.fleetledger.model.PaymentTransaction;
import com.fleetledger.model.SubscriptionPlan;
import com.fleetledger.model.SubscriptionStatus;
import com.fleetledger.repository.CouponRedemptionRepository;
import com.fleetledger.repository.CouponRepository;
import com.fleetledger.repository.OwnerSubscriptionRepository;
import com.fleetledger.repository.PaymentTransactionRepository;
import com.fleetledger.repository.SubscriptionPlanRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.annotation.Lazy;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.DayOfWeek;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.temporal.ChronoUnit;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;

@Slf4j
@Service
public class SubscriptionAndCouponService {

    private static final ZoneId IST_ZONE = ZoneId.of("Asia/Kolkata");
    private static final Set<SubscriptionStatus> ACTIVE_STATUSES =
            Set.of(SubscriptionStatus.ACTIVE, SubscriptionStatus.TRIAL);
    private static final Set<SubscriptionStatus> ACTIVE_AND_QUEUED_STATUSES =
            Set.of(SubscriptionStatus.ACTIVE, SubscriptionStatus.TRIAL, SubscriptionStatus.QUEUED);

    private final SubscriptionPlanRepository planRepository;
    private final CouponRepository couponRepository;
    private final CouponRedemptionRepository couponRedemptionRepository;
    private final OwnerSubscriptionRepository subscriptionRepository;
    private final RealtimeEventService realtimeEventService;
    private final PaymentTransactionRepository paymentTransactionRepository;
    private final RazorpayBillingService razorpayBillingService;

    public SubscriptionAndCouponService(
            SubscriptionPlanRepository planRepository,
            CouponRepository couponRepository,
            CouponRedemptionRepository couponRedemptionRepository,
            OwnerSubscriptionRepository subscriptionRepository,
            RealtimeEventService realtimeEventService,
            PaymentTransactionRepository paymentTransactionRepository,
            @Lazy RazorpayBillingService razorpayBillingService
    ) {
        this.planRepository = planRepository;
        this.couponRepository = couponRepository;
        this.couponRedemptionRepository = couponRedemptionRepository;
        this.subscriptionRepository = subscriptionRepository;
        this.realtimeEventService = realtimeEventService;
        this.paymentTransactionRepository = paymentTransactionRepository;
        this.razorpayBillingService = razorpayBillingService;
    }

    public List<SubscriptionPlan> getActivePublicPlans() {
        return planRepository.findAllByActiveTrueOrderBySortOrderAsc().stream()
                .filter(SubscriptionPlan::isPublicPlan)
                .toList();
    }

    public List<SubscriptionPlan> getAllPlans() {
        return planRepository.findAll();
    }

    public List<Coupon> getAllCoupons() {
        return couponRepository.findAll().stream()
                .filter(c -> c != null && c.isActive() && c.getUsedCount() < c.getMaxTotalUses())
                .toList();
    }

    public List<Coupon> getAvailableCouponsForOwner(Long ownerId) {
        Instant now = Instant.now();
        return couponRepository.findAll().stream()
                .filter(c -> c != null && c.isActive() && c.getUsedCount() < c.getMaxTotalUses())
                .filter(c -> c.getValidFrom() == null || !c.getValidFrom().isAfter(now))
                .filter(c -> c.getValidUntil() == null || !c.getValidUntil().isBefore(now))
                .filter(c -> c.getTargetOwnerId() == null || c.getTargetOwnerId().equals(ownerId))
                .filter(c -> ownerId == null || (
                        !couponRedemptionRepository.existsByCouponIdAndOwnerId(c.getId(), ownerId)
                                && !couponRedemptionRepository.existsByCouponCodeIgnoreCaseAndOwnerId(c.getCode(), ownerId)
                ))
                .toList();
    }

    public Optional<OwnerSubscription> getOwnerSubscription(Long ownerId) {
        if (ownerId == null) return Optional.empty();
        return subscriptionRepository
                .findFirstByOwnerIdAndStatusInOrderByEndsAtDesc(ownerId, ACTIVE_STATUSES)
                .or(() -> subscriptionRepository.findAllByOwnerIdOrderByCreatedAtDesc(ownerId).stream()
                        .filter(Objects::nonNull)
                        .findFirst());
    }

    public List<OwnerSubscription> getOwnerSubscriptionHistory(Long ownerId) {
        if (ownerId == null) return List.of();
        return subscriptionRepository.findAllByOwnerIdOrderByCreatedAtDesc(ownerId).stream()
                .filter(Objects::nonNull)
                .toList();
    }

    @Transactional(readOnly = true)
    public List<SubscriptionHistoryDto> getSubscriptionHistory(Long ownerId) {
        if (ownerId == null) {
            return List.of();
        }
        List<OwnerSubscription> subscriptions = subscriptionRepository.findAllByOwnerIdOrderByCreatedAtDesc(ownerId);
        List<SubscriptionHistoryDto> history = new ArrayList<>(subscriptions.size());
        for (OwnerSubscription sub : subscriptions) {
            if (sub != null) {
                history.add(toHistoryDto(sub));
            }
        }
        return history;
    }

    @Transactional
    public CancelQueuedPlanResponse cancelQueuedPlan(Long ownerId, Long subscriptionId, String reason) {
        OwnerSubscription sub = subscriptionRepository.findByIdAndOwnerId(subscriptionId, ownerId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Subscription not found"));

        SubscriptionStatus status = sub.getStatus();

        if (status == SubscriptionStatus.CANCELLED) {
            return new CancelQueuedPlanResponse(
                    sub.getId(),
                    SubscriptionStatus.CANCELLED.name(),
                    normalizeRefundState(sub.getRefundStatus()),
                    sub.getRefundAmountInr(),
                    sub.getRefundId(),
                    sub.getCancelledAt()
            );
        }

        if (status != SubscriptionStatus.QUEUED) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Only unused queued plans can be cancelled from this endpoint"
            );
        }

        Instant now = Instant.now();
        sub.setStatus(SubscriptionStatus.CANCELLED);
        sub.setCancelledAt(now);
        sub.setCancellationReason(
                (reason != null && !reason.isBlank()) ? reason.trim() : "Queued plan cancelled by owner"
        );

        BigDecimal refundableAmount = sub.getAmountPaidInr() != null
                ? sub.getAmountPaidInr()
                : sub.getLockedPriceInr();

        String paymentId = (sub.getRazorpayPaymentId() != null && !sub.getRazorpayPaymentId().isBlank())
                ? sub.getRazorpayPaymentId().trim()
                : (sub.getLastPaymentReference() != null ? sub.getLastPaymentReference().trim() : null);

        if ((paymentId == null || paymentId.isBlank())
                && sub.getRazorpayOrderId() != null && !sub.getRazorpayOrderId().isBlank()) {
            paymentId = paymentTransactionRepository.findByGatewayOrderId(sub.getRazorpayOrderId().trim())
                    .map(PaymentTransaction::getGatewayPaymentId)
                    .filter(id -> id != null && !id.isBlank())
                    .orElse(null);
        }

        if (paymentId != null && !paymentId.isBlank()
                && refundableAmount != null && refundableAmount.compareTo(BigDecimal.ZERO) > 0) {
            if (sub.getRefundId() == null || sub.getRefundId().isBlank()) {
                try {
                    JsonNode refundJson = razorpayBillingService.createRefund(
                            paymentId,
                            refundableAmount,
                            sub.getCancellationReason()
                    );
                    if (refundJson != null) {
                        String refundId = refundJson.path("id").asText("").trim();
                        if (!refundId.isBlank()) {
                            sub.setRefundId(refundId);
                        }
                        String gwStatus = refundJson.path("status").asText("PROCESSING").trim().toUpperCase(Locale.ROOT);
                        sub.setRefundStatus(switch (gwStatus) {
                            case "PROCESSED", "REFUNDED" -> "REFUNDED";
                            case "FAILED" -> "FAILED";
                            default -> "PROCESSING";
                        });
                        long refundedPaise = refundJson.path("amount").asLong(-1L);
                        sub.setRefundAmountInr(
                                refundedPaise >= 0 ? BigDecimal.valueOf(refundedPaise, 2) : refundableAmount
                        );
                        sub.setRefundUpdatedAt(now);
                    } else {
                        sub.setRefundStatus("PROCESSING");
                        sub.setRefundAmountInr(refundableAmount);
                        sub.setRefundUpdatedAt(now);
                    }
                } catch (Exception ex) {
                    log.error("Razorpay refund creation failed for sub={} paymentId={}: {}",
                            sub.getId(), paymentId, ex.getMessage(), ex);
                    sub.setRefundStatus("FAILED");
                    sub.setRefundAmountInr(refundableAmount);
                    sub.setRefundUpdatedAt(now);
                }
            }
        } else {
            sub.setRefundStatus("NONE");
            sub.setRefundAmountInr(BigDecimal.ZERO);
            sub.setRefundUpdatedAt(now);
        }

        sub.setUpdatedAt(now);
        OwnerSubscription saved = subscriptionRepository.save(sub);

        compactQueuedPlansAfterCancel(ownerId, now);

        realtimeEventService.publishToOwner(ownerId, "subscription.cancelled", saved);

        return new CancelQueuedPlanResponse(
                saved.getId(),
                saved.getStatus().name(),
                normalizeRefundState(saved.getRefundStatus()),
                saved.getRefundAmountInr(),
                saved.getRefundId(),
                saved.getCancelledAt()
        );
    }

    private void compactQueuedPlansAfterCancel(Long ownerId, Instant now) {
        Instant cursor = subscriptionRepository
                .findFirstByOwnerIdAndStatusInOrderByEndsAtDesc(ownerId, ACTIVE_STATUSES)
                .map(OwnerSubscription::getEndsAt)
                .filter(end -> end != null && end.isAfter(now))
                .orElse(now);

        List<OwnerSubscription> queued = subscriptionRepository.findAllByOwnerIdOrderByCreatedAtDesc(ownerId)
                .stream()
                .filter(s -> s != null && s.getStatus() == SubscriptionStatus.QUEUED)
                .sorted(Comparator
                        .comparing((OwnerSubscription s) -> s.getStartsAt() != null ? s.getStartsAt() : Instant.MAX)
                        .thenComparing(OwnerSubscription::getId))
                .toList();

        for (OwnerSubscription q : queued) {
            long durationSeconds = (q.getStartsAt() != null && q.getEndsAt() != null && q.getEndsAt().isAfter(q.getStartsAt()))
                    ? Duration.between(q.getStartsAt(), q.getEndsAt()).getSeconds()
                    : ("ANNUAL".equalsIgnoreCase(q.getBillingCycle()) || "YEARLY".equalsIgnoreCase(q.getBillingCycle())
                            ? Duration.ofDays(365).getSeconds()
                            : Duration.ofDays(30).getSeconds());

            Instant nextStart = cursor;
            Instant nextEnd = nextStart.plusSeconds(Math.max(86400L, durationSeconds));
            q.setStartsAt(nextStart);
            q.setEndsAt(nextEnd);
            q.setUpdatedAt(now);
            OwnerSubscription shifted = subscriptionRepository.save(q);
            realtimeEventService.publishToOwner(ownerId, "subscription.queued.shifted", shifted);
            cursor = nextEnd;
        }
    }

    @Transactional(readOnly = true)
    public RefundStatusDto getRefundStatus(Long ownerId, Long subscriptionId) {
        OwnerSubscription sub = subscriptionRepository.findByIdAndOwnerId(subscriptionId, ownerId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Subscription not found"));

        return new RefundStatusDto(
                sub.getId(),
                sub.getStatus() != null ? sub.getStatus().name() : "UNKNOWN",
                normalizeRefundState(sub.getRefundStatus()),
                sub.getRefundAmountInr(),
                sub.getRefundId(),
                sub.getRazorpayPaymentId(),
                sub.getRefundUpdatedAt() != null ? sub.getRefundUpdatedAt() : sub.getCancelledAt()
        );
    }

    public boolean hasActiveSubscription(Long ownerId) {
        if (ownerId == null) return false;
        Instant now = Instant.now();
        return subscriptionRepository
                .findFirstByOwnerIdAndStatusInOrderByEndsAtDesc(ownerId, ACTIVE_STATUSES)
                .filter(sub -> sub.getEndsAt() == null || sub.getEndsAt().isAfter(now))
                .isPresent();
    }

    public OwnerSubscription requireActiveSubscription(Long ownerId) {
        OwnerSubscription sub = getOwnerSubscription(ownerId)
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.PAYMENT_REQUIRED,
                        "Active subscription required. Purchase a plan to continue."
                ));

        SubscriptionStatus st = sub.getStatus();
        if (st != SubscriptionStatus.ACTIVE && st != SubscriptionStatus.TRIAL) {
            throw new ResponseStatusException(
                    HttpStatus.PAYMENT_REQUIRED,
                    "Subscription is " + st + ". Renew your plan to continue."
            );
        }
        if (sub.getEndsAt() != null && sub.getEndsAt().isBefore(Instant.now())) {
            throw new ResponseStatusException(
                    HttpStatus.PAYMENT_REQUIRED,
                    "Your subscription has expired. Renew your plan to continue."
            );
        }
        return sub;
    }

    public void assertVehicleQuota(Long ownerId, long currentVehicleCount) {
        OwnerSubscription sub = requireActiveSubscription(ownerId);
        SubscriptionPlan plan = sub.getPlan();
        if (plan != null && plan.getMaxVehicles() != null && plan.getMaxVehicles() >= 0
                && currentVehicleCount >= plan.getMaxVehicles()) {
            throw new ResponseStatusException(
                    HttpStatus.FORBIDDEN,
                    "Vehicle limit reached (" + plan.getMaxVehicles() + ") for your "
                            + plan.getDisplayName() + " plan."
            );
        }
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
                .amountPaidInr(BigDecimal.ZERO)
                .startsAt(now)
                .endsAt(now.plus(days, ChronoUnit.DAYS))
                .build());
    }

    @Transactional
    public SubscriptionPlan upsertPlan(Long superOwnerId, Long planId, SubscriptionPlan input) {
        SubscriptionPlan plan;
        if (planId != null) {
            plan = planRepository.findById(planId)
                    .orElseThrow(() -> new IllegalArgumentException("Plan not found: " + planId));
        } else {
            if (input.getPlanCode() == null || input.getPlanCode().isBlank()) {
                throw new IllegalArgumentException("planCode is required");
            }
            plan = SubscriptionPlan.builder()
                    .planCode(input.getPlanCode().trim().toUpperCase(Locale.ROOT))
                    .build();
        }

        if (input.getPlanCode() != null && !input.getPlanCode().isBlank()) {
            plan.setPlanCode(input.getPlanCode().trim().toUpperCase(Locale.ROOT));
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
    public void deletePlan(Long planId) {
        if (!planRepository.existsById(planId)) {
            throw new IllegalArgumentException("Plan not found: " + planId);
        }
        try {
            planRepository.deleteById(planId);
            planRepository.flush();
        } catch (DataIntegrityViolationException ex) {
            throw new IllegalStateException(
                    "Cannot delete plan #" + planId + " because it is linked to existing subscriptions.",
                    ex
            );
        }
    }

    @Transactional
    public void deleteCoupon(Long couponId) {
        if (!couponRepository.existsById(couponId)) {
            throw new IllegalArgumentException("Coupon not found: " + couponId);
        }
        try {
            couponRepository.deleteById(couponId);
            couponRepository.flush();
        } catch (DataIntegrityViolationException ex) {
            throw new IllegalStateException(
                    "Cannot delete coupon #" + couponId + " because it has already been used.",
                    ex
            );
        }
    }

    @Transactional
    public Coupon createCoupon(Long superOwnerId, Coupon req) {
        if (req.getCode() == null || req.getCode().isBlank()) {
            throw new IllegalArgumentException("code is required");
        }
        if (req.getDiscountPercent() == null
                || req.getDiscountPercent().compareTo(BigDecimal.ZERO) <= 0
                || req.getDiscountPercent().compareTo(BigDecimal.valueOf(100)) > 0) {
            throw new IllegalArgumentException("discountPercent must be between 0.01 and 100");
        }
        if (req.getValidFrom() == null || req.getValidUntil() == null || req.getValidUntil().isBefore(req.getValidFrom())) {
            throw new IllegalArgumentException("validUntil must be after validFrom");
        }
        int maxUses = (req.getMaxTotalUses() != null && req.getMaxTotalUses() > 0)
                ? req.getMaxTotalUses()
                : 100;
        Coupon coupon = Coupon.builder()
                .code(req.getCode().trim().toUpperCase(Locale.ROOT))
                .discountPercent(req.getDiscountPercent())
                .maxDiscountAmountInr(req.getMaxDiscountAmountInr())
                .targetOwnerId(req.getTargetOwnerId())
                .validFrom(req.getValidFrom())
                .validUntil(req.getValidUntil())
                .maxTotalUses(maxUses)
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

        String cycle = normalizeCycle(billingCycle);
        BigDecimal baseAmount = "ANNUAL".equals(cycle)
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
        if (ownerId != null && (
                couponRedemptionRepository.existsByCouponIdAndOwnerId(coupon.getId(), ownerId)
                        || couponRedemptionRepository.existsByCouponCodeIgnoreCaseAndOwnerId(coupon.getCode(), ownerId)
        )) {
            throw new IllegalArgumentException("You have already used coupon " + coupon.getCode());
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
            int nextUsed = c.getUsedCount() + 1;
            c.setUsedCount(nextUsed);
            if (nextUsed >= c.getMaxTotalUses()) {
                c.setActive(false);
                couponRepository.save(c);
                try {
                    couponRepository.delete(c);
                    couponRepository.flush();
                    realtimeEventService.publishToSuperOwner("coupon.deleted", Map.of("id", c.getId(), "code", c.getCode()));
                } catch (DataIntegrityViolationException ex) {
                    log.warn("Coupon {} exhausted but retained for FK history; marked inactive", c.getCode());
                }
            } else {
                couponRepository.save(c);
            }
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
        String cycle = normalizeCycle(billingCycle);
        int safeDays = Math.max(1, daysValid);
        BigDecimal price = customPriceInr != null
                ? customPriceInr
                : ("ANNUAL".equals(cycle) ? plan.getAnnualPriceInr() : plan.getMonthlyPriceInr());

        SubscriptionStatus effectiveStatus = status != null ? status : SubscriptionStatus.ACTIVE;

        if (effectiveStatus == SubscriptionStatus.QUEUED) {
            Instant queueStart = subscriptionRepository
                    .findFirstByOwnerIdAndStatusInOrderByEndsAtDesc(ownerId, ACTIVE_AND_QUEUED_STATUSES)
                    .map(OwnerSubscription::getEndsAt)
                    .filter(u -> u != null && u.isAfter(now))
                    .orElse(now);

            OwnerSubscription queued = OwnerSubscription.builder()
                    .ownerId(ownerId)
                    .plan(plan)
                    .billingCycle(billingCycle != null && !billingCycle.isBlank() ? cycle : "QUEUED")
                    .status(SubscriptionStatus.QUEUED)
                    .lockedPriceInr(price)
                    .amountPaidInr(price)
                    .startsAt(queueStart)
                    .endsAt(queueStart.plus(safeDays, ChronoUnit.DAYS))
                    .adminNote(adminNote)
                    .updatedAt(now)
                    .build();

            OwnerSubscription saved = subscriptionRepository.save(queued);
            realtimeEventService.publishToOwner(ownerId, "subscription.queued", saved);
            return saved;
        }

        OwnerSubscription sub = subscriptionRepository
                .findFirstByOwnerIdAndStatusInOrderByEndsAtDesc(ownerId, ACTIVE_STATUSES)
                .orElseGet(() -> OwnerSubscription.builder().ownerId(ownerId).startsAt(now).build());

        sub.setPlan(plan);
        sub.setBillingCycle(billingCycle != null && !billingCycle.isBlank() ? cycle : "MANUAL_GRANT");
        sub.setStatus(effectiveStatus);
        sub.setLockedPriceInr(price);
        sub.setAmountPaidInr(price);
        if (sub.getStartsAt() == null) {
            sub.setStartsAt(now);
        }
        sub.setEndsAt(now.plus(safeDays, ChronoUnit.DAYS));
        sub.setAdminNote(adminNote);
        sub.setUpdatedAt(now);

        OwnerSubscription saved = subscriptionRepository.save(sub);
        realtimeEventService.publishToOwner(ownerId, "subscription.updated", saved);
        return saved;
    }

    @Transactional
    public OwnerSubscription extendDays(Long ownerId, int extraDays, String adminNote) {
        OwnerSubscription sub = subscriptionRepository
                .findFirstByOwnerIdAndStatusInOrderByEndsAtDesc(ownerId, ACTIVE_STATUSES)
                .orElseGet(() -> getOwnerSubscription(ownerId)
                        .orElseThrow(() -> new IllegalArgumentException("No subscription found for owner " + ownerId)));
        Instant base = sub.getEndsAt() != null && sub.getEndsAt().isAfter(Instant.now())
                ? sub.getEndsAt()
                : Instant.now();
        sub.setEndsAt(base.plus(Math.max(1, extraDays), ChronoUnit.DAYS));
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

    public record CouponUpdateRequest(
            String code,
            Integer discountPercent,
            Integer maxDiscountAmountInr,
            Integer maxTotalUses,
            Boolean active
    ) {}

    public record SubscriptionUpdateRequest(
            Long planId,
            SubscriptionStatus status,
            Instant startDate,
            Instant endDate,
            Integer customPriceInr,
            String adminNote
    ) {}

    public Map<String, Object> getSalesHistory(String range) {
        String normalized = (range == null || range.isBlank()) ? "month" : range.trim().toLowerCase(Locale.ROOT);
        if (!normalized.equals("week") && !normalized.equals("month") && !normalized.equals("year")) {
            normalized = "month";
        }

        List<PaymentTransaction> txns;
        try {
            txns = paymentTransactionRepository.findAll();
        } catch (Exception ex) {
            log.warn("Failed to load payment transactions for sales history (range={}): {}", normalized, ex.getMessage());
            Map<String, Object> fallback = new LinkedHashMap<>();
            fallback.put("range", normalized);
            fallback.put("totalRevenueInr", 0L);
            fallback.put("totalOrders", 0L);
            fallback.put("series", List.of());
            return fallback;
        }

        Map<String, long[]> buckets = new LinkedHashMap<>();
        long totalRevenue = 0L;
        long totalOrders = 0L;

        for (PaymentTransaction tx : txns) {
            if (tx == null || tx.getAmountInr() == null) continue;
            String status = tx.getStatus() == null ? "" : tx.getStatus().trim().toUpperCase(Locale.ROOT);
            if (!status.equals("PAID") && !status.equals("CAPTURED") && !status.equals("SUCCESS")) {
                continue;
            }
            Instant ts = tx.getCreatedAt() != null ? tx.getCreatedAt() : Instant.now();
            ZonedDateTime zdt = ts.atZone(IST_ZONE);

            String key = switch (normalized) {
                case "week" -> zdt.toLocalDate()
                        .with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
                        .toString();
                case "year" -> String.valueOf(zdt.getYear());
                default -> String.format("%04d-%02d", zdt.getYear(), zdt.getMonthValue());
            };

            long amount = tx.getAmountInr().longValue();
            long[] acc = buckets.computeIfAbsent(key, k -> new long[]{0L, 0L});
            acc[0] += amount;
            acc[1] += 1L;
            totalRevenue += amount;
            totalOrders += 1L;
        }

        Map<String, Map<String, Object>> series = new TreeMap<>();
        for (Map.Entry<String, long[]> entry : buckets.entrySet()) {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("period", entry.getKey());
            row.put("revenueInr", entry.getValue()[0]);
            row.put("orders", entry.getValue()[1]);
            series.put(entry.getKey(), row);
        }

        Map<String, Object> res = new LinkedHashMap<>();
        res.put("range", normalized);
        res.put("totalRevenueInr", totalRevenue);
        res.put("totalOrders", totalOrders);
        res.put("series", List.copyOf(series.values()));
        return res;
    }

    @Transactional
    public Coupon updateCoupon(Long couponId, CouponUpdateRequest req) {
        Coupon coupon = couponRepository.findById(couponId)
                .orElseThrow(() -> new IllegalArgumentException("Coupon not found: " + couponId));

        if (req.code() != null && !req.code().isBlank()) {
            coupon.setCode(req.code().trim().toUpperCase(Locale.ROOT));
        }
        if (req.discountPercent() != null) {
            if (req.discountPercent() <= 0 || req.discountPercent() > 100) {
                throw new IllegalArgumentException("discountPercent must be between 1 and 100");
            }
            coupon.setDiscountPercent(BigDecimal.valueOf(req.discountPercent()));
        }
        if (req.maxDiscountAmountInr() != null) {
            if (req.maxDiscountAmountInr() < 0) {
                throw new IllegalArgumentException("maxDiscountAmountInr cannot be negative");
            }
            coupon.setMaxDiscountAmountInr(BigDecimal.valueOf(req.maxDiscountAmountInr()));
        }
        if (req.maxTotalUses() != null && req.maxTotalUses() > 0) {
            coupon.setMaxTotalUses(req.maxTotalUses());
        }
        if (req.active() != null) {
            coupon.setActive(req.active());
        }
        return couponRepository.save(coupon);
    }

    @Transactional
    public OwnerSubscription updateSubscription(Long ownerId, SubscriptionUpdateRequest req) {
        OwnerSubscription sub = getOwnerSubscription(ownerId)
                .orElseThrow(() -> new IllegalArgumentException("Subscription not found for owner: " + ownerId));

        if (req.planId() != null) {
            SubscriptionPlan plan = planRepository.findById(req.planId())
                    .orElseThrow(() -> new IllegalArgumentException("Plan not found: " + req.planId()));
            sub.setPlan(plan);
        }
        if (req.status() != null) {
            sub.setStatus(req.status());
        }
        if (req.startDate() != null) {
            sub.setStartsAt(req.startDate());
        }
        if (req.endDate() != null) {
            sub.setEndsAt(req.endDate());
        }
        if (req.customPriceInr() != null) {
            BigDecimal price = BigDecimal.valueOf(req.customPriceInr());
            sub.setLockedPriceInr(price);
            sub.setAmountPaidInr(price);
        }
        if (req.adminNote() != null) {
            sub.setAdminNote(req.adminNote());
        }
        sub.setUpdatedAt(Instant.now());
        OwnerSubscription saved = subscriptionRepository.save(sub);
        realtimeEventService.publishToOwner(ownerId, "subscription.updated", saved);
        return saved;
    }

    @Transactional
    public OwnerSubscription cancelSubscription(Long ownerId, String reason) {
        OwnerSubscription sub = getOwnerSubscription(ownerId)
                .orElseThrow(() -> new IllegalArgumentException("No subscription found for owner " + ownerId));
        Instant now = Instant.now();
        sub.setStatus(SubscriptionStatus.CANCELLED);
        sub.setCancelledAt(now);
        sub.setCancellationReason(reason != null ? reason : "Cancelled by SUPER_OWNER");
        sub.setAdminNote(reason != null ? reason : "Cancelled by SUPER_OWNER");
        sub.setUpdatedAt(now);
        OwnerSubscription saved = subscriptionRepository.save(sub);
        realtimeEventService.publishToOwner(ownerId, "subscription.cancelled", saved);
        return saved;
    }

    private SubscriptionHistoryDto toHistoryDto(OwnerSubscription sub) {
        SubscriptionPlan plan = sub.getPlan();
        return new SubscriptionHistoryDto(
                sub.getId(),
                sub.getId(),
                plan != null ? plan.getId() : null,
                plan != null
                        ? (plan.getDisplayName() != null ? plan.getDisplayName() : plan.getPlanCode())
                        : "Subscription Plan",
                sub.getBillingCycle(),
                sub.getStatus() != null ? sub.getStatus().name() : "UNKNOWN",
                sub.getStartsAt(),
                sub.getEndsAt(),
                sub.getAmountPaidInr() != null ? sub.getAmountPaidInr() : sub.getLockedPriceInr(),
                sub.getCouponCode(),
                plan != null ? plan.getMaxVehicles() : null,
                null,
                sub.getRazorpayOrderId(),
                normalizeRefundState(sub.getRefundStatus()),
                sub.getRefundAmountInr(),
                sub.getRefundId(),
                sub.getRefundUpdatedAt()
        );
    }

    private static String normalizeRefundState(String raw) {
        if (raw == null || raw.isBlank()) return "NONE";
        return switch (raw.trim().toUpperCase(Locale.ROOT)) {
            case "PROCESSED", "COMPLETED", "SUCCESS", "REFUNDED" -> "REFUNDED";
            case "INITIATED", "PROCESSING", "PENDING" -> "PROCESSING";
            case "FAILED", "REJECTED" -> "FAILED";
            default -> raw.trim().toUpperCase(Locale.ROOT);
        };
    }

    private static String normalizeCycle(String billingCycle) {
        if (billingCycle == null || billingCycle.isBlank()) return "MONTHLY";
        String c = billingCycle.trim().toUpperCase(Locale.ROOT);
        return ("YEARLY".equals(c) || "ANNUAL".equals(c)) ? "ANNUAL" : "MONTHLY";
    }
}
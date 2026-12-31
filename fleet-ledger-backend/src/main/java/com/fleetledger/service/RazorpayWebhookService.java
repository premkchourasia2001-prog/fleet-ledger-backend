package com.fleetledger.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fleetledger.model.Coupon;
import com.fleetledger.model.CouponRedemption;
import com.fleetledger.model.OwnerSubscription;
import com.fleetledger.model.PaymentTransaction;
import com.fleetledger.model.RazorpayWebhookEvent;
import com.fleetledger.model.SubscriptionStatus;
import com.fleetledger.repository.CouponRedemptionRepository;
import com.fleetledger.repository.CouponRepository;
import com.fleetledger.repository.OwnerSubscriptionRepository;
import com.fleetledger.repository.PaymentTransactionRepository;
import com.fleetledger.repository.RazorpayWebhookEventRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.HexFormat;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;

@Slf4j
@Service
@RequiredArgsConstructor
public class RazorpayWebhookService {

    private static final int MAX_PAYLOAD_BYTES = 1_048_576; // 1 MB guard
    private static final Set<SubscriptionStatus> ACTIVE_AND_QUEUED =
            Set.of(SubscriptionStatus.ACTIVE, SubscriptionStatus.TRIAL, SubscriptionStatus.QUEUED);

    private final PaymentTransactionRepository transactionRepository;
    private final OwnerSubscriptionRepository ownerSubscriptionRepository;
    private final RazorpayWebhookEventRepository webhookEventRepository;
    private final SubscriptionAndCouponService subscriptionService;
    private final CouponRepository couponRepository;
    private final CouponRedemptionRepository couponRedemptionRepository;
    private final RealtimeEventService realtimeEventService;
    private final ObjectMapper objectMapper;

    @Value("${app.razorpay.webhook-secret:}")
    private String webhookSecret;

    public boolean verifySignature(String rawPayload, String providedSignature) {
        if (webhookSecret == null || webhookSecret.isBlank()
                || rawPayload == null || providedSignature == null || providedSignature.isBlank()) {
            return false;
        }
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(webhookSecret.trim().getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            String expected = HexFormat.of().formatHex(mac.doFinal(rawPayload.getBytes(StandardCharsets.UTF_8)));
            return MessageDigest.isEqual(
                    expected.toLowerCase(Locale.ROOT).getBytes(StandardCharsets.UTF_8),
                    providedSignature.trim().toLowerCase(Locale.ROOT).getBytes(StandardCharsets.UTF_8)
            );
        } catch (Exception e) {
            log.error("Failed to verify Razorpay webhook signature", e);
            return false;
        }
    }

    @Transactional
    public void processEvent(String rawPayload) throws Exception {
        if (rawPayload == null || rawPayload.isBlank()) {
            throw new IllegalArgumentException("Empty webhook payload");
        }
        byte[] payloadBytes = rawPayload.getBytes(StandardCharsets.UTF_8);
        if (payloadBytes.length > MAX_PAYLOAD_BYTES) {
            throw new IllegalArgumentException("Webhook payload exceeds maximum allowed size");
        }

        JsonNode root = objectMapper.readTree(rawPayload);
        String event = root.path("event").asText("").trim();
        log.info("Received payment webhook event: {}", event);

        JsonNode paymentEntity = root.path("payload").path("payment").path("entity");
        JsonNode orderEntity = root.path("payload").path("order").path("entity");
        JsonNode refundEntity = root.path("payload").path("refund").path("entity");

        String eventId = root.path("event_id").asText("").trim();
        String orderId = firstNonBlank(
                paymentEntity.path("order_id").asText(""),
                orderEntity.path("id").asText("")
        );
        String paymentId = firstNonBlank(
                paymentEntity.path("id").asText(""),
                refundEntity.path("payment_id").asText("")
        );
        String refundId = refundEntity.path("id").asText("").trim();
        long refundAmountPaise = refundEntity.path("amount").asLong(-1L);

        if (eventId.isBlank()) {
            eventId = sha256Hex(event + ":" + orderId + ":" + paymentId + ":" + refundId + ":" + rawPayload);
        }
        if (webhookEventRepository.existsByEventId(eventId)) {
            log.info("Ignoring duplicate Razorpay webhook eventId={}", eventId);
            return;
        }

        Optional<PaymentTransaction> txOpt = !orderId.isBlank()
                ? transactionRepository.findByGatewayOrderId(orderId)
                : Optional.empty();

        if (event.startsWith("refund.")) {
            String mappedState = switch (event) {
                case "refund.processed" -> "REFUNDED";
                case "refund.failed" -> "FAILED";
                default -> "PROCESSING";
            };
            if ("refund.processed".equals(event)) {
                txOpt.ifPresent(tx -> {
                    tx.setStatus("REFUNDED");
                    tx.setUpdatedAt(Instant.now());
                    transactionRepository.save(tx);
                });
            }
            reconcileRefundOnSubscription(orderId, paymentId, refundId, refundAmountPaise, mappedState);
        } else if (txOpt.isPresent()) {
            PaymentTransaction tx = txOpt.get();

            switch (event) {
                case "payment.captured", "order.paid" -> {
                    if (isRefunded(tx.getStatus()) || isSettled(tx.getStatus())) {
                        attachPaymentRefsToSubscription(tx, paymentId);
                        break;
                    }
                    if (!paymentId.isBlank() && transactionRepository.findByGatewayPaymentId(paymentId).isPresent()) {
                        attachPaymentRefsToSubscription(tx, paymentId);
                        break;
                    }

                    String currency = paymentEntity.path("currency").asText(orderEntity.path("currency").asText("")).trim();
                    if (!currency.isBlank() && !"INR".equalsIgnoreCase(currency)) {
                        throw new SecurityException("Unexpected Razorpay currency: " + currency);
                    }

                    long amountPaise = paymentEntity.has("amount")
                            ? paymentEntity.path("amount").asLong(-1L)
                            : orderEntity.path("amount").asLong(-1L);
                    if (amountPaise >= 0 && tx.getAmountInr() != null) {
                        long expectedPaise = tx.getAmountInr()
                                .setScale(2, RoundingMode.HALF_UP)
                                .multiply(BigDecimal.valueOf(100))
                                .setScale(0, RoundingMode.HALF_UP)
                                .longValueExact();
                        if (amountPaise != expectedPaise) {
                            throw new SecurityException("Webhook amount mismatch for order " + orderId);
                        }
                    }

                    if (!paymentId.isBlank()) {
                        tx.setGatewayPaymentId(paymentId);
                    }
                    tx.setStatus("CAPTURED");
                    tx.setUpdatedAt(Instant.now());
                    transactionRepository.save(tx);

                    String cycle = normalizeCycle(tx.getBillingCycle());
                    int days = "ANNUAL".equals(cycle) ? 365 : 30;
                    boolean hasActive = subscriptionService.hasActiveSubscription(tx.getOwnerId());
                    SubscriptionStatus targetStatus = hasActive
                            ? SubscriptionStatus.QUEUED
                            : SubscriptionStatus.ACTIVE;

                    OwnerSubscription savedSub = subscriptionService.grantOrUpdateSubscription(
                            tx.getOwnerId(),
                            tx.getPlanId(),
                            cycle,
                            days,
                            targetStatus,
                            tx.getAmountInr(),
                            "Razorpay payment captured: " + paymentId
                    );
                    persistPaymentRefs(savedSub, tx, paymentId);
                    consumeCouponOncePerOwner(tx);
                }
                case "payment.failed" -> {
                    if (!isSettled(tx.getStatus()) && !isRefunded(tx.getStatus())) {
                        if (!paymentId.isBlank()) {
                            tx.setGatewayPaymentId(paymentId);
                        }
                        tx.setStatus("FAILED");
                        tx.setUpdatedAt(Instant.now());
                        transactionRepository.save(tx);
                    }
                }
                default -> log.info("Ignoring unhandled Razorpay event: {}", event);
            }
        } else {
            log.info("Ignoring unhandled or unmatched Razorpay event: {} (orderId={})", event, orderId);
        }

        try {
            webhookEventRepository.save(RazorpayWebhookEvent.builder()
                    .eventId(eventId)
                    .eventType(event)
                    .orderId(orderId.isBlank() ? null : orderId)
                    .paymentId(paymentId.isBlank() ? null : paymentId)
                    .status("PROCESSED")
                    .build());
        } catch (DataIntegrityViolationException dup) {
            log.info("Concurrent duplicate Razorpay webhook eventId={}", eventId);
        }
    }

    private void persistPaymentRefs(OwnerSubscription sub, PaymentTransaction tx, String paymentId) {
        if (sub == null) return;
        boolean changed = false;
        if (tx.getGatewayOrderId() != null && !tx.getGatewayOrderId().isBlank()) {
            sub.setRazorpayOrderId(tx.getGatewayOrderId());
            changed = true;
        }
        String effectivePaymentId = firstNonBlank(paymentId, tx.getGatewayPaymentId());
        if (!effectivePaymentId.isBlank()) {
            sub.setRazorpayPaymentId(effectivePaymentId);
            sub.setLastPaymentReference(effectivePaymentId);
            changed = true;
        }
        if (tx.getAmountInr() != null) {
            sub.setAmountPaidInr(tx.getAmountInr());
            changed = true;
        }
        if (changed) {
            sub.setUpdatedAt(Instant.now());
            ownerSubscriptionRepository.save(sub);
        }
    }

    private void attachPaymentRefsToSubscription(PaymentTransaction tx, String paymentId) {
        if (tx.getOwnerId() == null) return;
        if (tx.getGatewayOrderId() != null && !tx.getGatewayOrderId().isBlank()) {
            Optional<OwnerSubscription> byOrder = ownerSubscriptionRepository
                    .findAllByOwnerIdOrderByCreatedAtDesc(tx.getOwnerId())
                    .stream()
                    .filter(s -> s != null && tx.getGatewayOrderId().equals(s.getRazorpayOrderId()))
                    .findFirst();
            if (byOrder.isPresent()) {
                persistPaymentRefs(byOrder.get(), tx, paymentId);
                return;
            }
        }
        ownerSubscriptionRepository
                .findFirstByOwnerIdAndStatusInOrderByEndsAtDesc(tx.getOwnerId(), ACTIVE_AND_QUEUED)
                .ifPresent(sub -> persistPaymentRefs(sub, tx, paymentId));
    }

    private void reconcileRefundOnSubscription(
            String orderId,
            String paymentId,
            String refundId,
            long refundAmountPaise,
            String refundStatus
    ) {
        Optional<OwnerSubscription> subOpt = Optional.empty();
        if (!refundId.isBlank()) {
            subOpt = ownerSubscriptionRepository.findByRefundId(refundId);
        }
        if (subOpt.isEmpty() && !paymentId.isBlank()) {
            subOpt = ownerSubscriptionRepository.findByRazorpayPaymentId(paymentId);
        }
        if (subOpt.isEmpty() && !orderId.isBlank()) {
            subOpt = transactionRepository.findByGatewayOrderId(orderId)
                    .flatMap(tx -> ownerSubscriptionRepository
                            .findAllByOwnerIdOrderByCreatedAtDesc(tx.getOwnerId())
                            .stream()
                            .filter(s -> s != null && orderId.equals(s.getRazorpayOrderId()))
                            .findFirst());
        }
        subOpt.ifPresent(sub -> {
            Instant now = Instant.now();
            if (!refundId.isBlank()) {
                sub.setRefundId(refundId);
            }
            sub.setRefundStatus(refundStatus);
            if (refundAmountPaise >= 0) {
                sub.setRefundAmountInr(BigDecimal.valueOf(refundAmountPaise, 2));
            }
            sub.setRefundUpdatedAt(now);
            sub.setUpdatedAt(now);
            OwnerSubscription saved = ownerSubscriptionRepository.save(sub);
            String eventName = switch (refundStatus) {
                case "REFUNDED" -> "subscription.refunded";
                case "FAILED" -> "subscription.refund.failed";
                default -> "subscription.refund.processing";
            };
            realtimeEventService.publishToOwner(saved.getOwnerId(), eventName, saved);
        });
    }

    private void consumeCouponOncePerOwner(PaymentTransaction tx) {
        String rawCode = tx.getCouponCode();
        if (rawCode == null || rawCode.isBlank()) {
            return;
        }
        String couponCode = rawCode.trim().toUpperCase(Locale.ROOT);

        Coupon coupon = couponRepository.findByCodeIgnoreCase(couponCode).orElse(null);
        if (coupon == null) {
            log.warn("Coupon {} not found during webhook settlement for order {}",
                    couponCode, tx.getGatewayOrderId());
            return;
        }

        if (couponRedemptionRepository.existsByCouponIdAndOwnerId(coupon.getId(), tx.getOwnerId())
                || couponRedemptionRepository.existsByCouponCodeIgnoreCaseAndOwnerId(couponCode, tx.getOwnerId())) {
            log.warn("Duplicate coupon redemption blocked for owner {} and coupon {} (order {})",
                    tx.getOwnerId(), couponCode, tx.getGatewayOrderId());
            return;
        }

        try {
            couponRedemptionRepository.saveAndFlush(CouponRedemption.builder()
                    .couponId(coupon.getId())
                    .couponCode(couponCode)
                    .ownerId(tx.getOwnerId())
                    .orderId(tx.getGatewayOrderId())
                    .redeemedAt(Instant.now())
                    .build());
        } catch (DataIntegrityViolationException dup) {
            log.warn("Concurrent duplicate coupon redemption blocked for owner {} and coupon {}",
                    tx.getOwnerId(), couponCode);
            return;
        }

        int updated = couponRepository.consumeCouponAtomically(couponCode);
        if (updated == 0) {
            log.warn("Coupon {} could not be atomically consumed for order {}",
                    couponCode, tx.getGatewayOrderId());
            return;
        }

        try {
            couponRepository.deleteExhaustedCoupons();
        } catch (DataIntegrityViolationException ex) {
            log.warn("Exhausted coupon {} retained due to FK reference; marked inactive", couponCode);
        }
    }

    private static boolean isSettled(String status) {
        if (status == null) return false;
        String s = status.trim().toUpperCase(Locale.ROOT);
        return "PAID".equals(s) || "CAPTURED".equals(s) || "SUCCESS".equals(s);
    }

    private static boolean isRefunded(String status) {
        if (status == null) return false;
        return "REFUNDED".equals(status.trim().toUpperCase(Locale.ROOT));
    }

    private static String normalizeCycle(String billingCycle) {
        if (billingCycle == null || billingCycle.isBlank()) return "MONTHLY";
        String c = billingCycle.trim().toUpperCase(Locale.ROOT);
        return ("YEARLY".equals(c) || "ANNUAL".equals(c)) ? "ANNUAL" : "MONTHLY";
    }

    private static String sha256Hex(String input) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(md.digest(input.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private static String firstNonBlank(String a, String b) {
        if (a != null && !a.isBlank()) return a.trim();
        if (b != null && !b.isBlank()) return b.trim();
        return "";
    }
}
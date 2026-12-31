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
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Lazy;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.RestClient;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

@Slf4j
@Service
public class RazorpayBillingService{

    private static final String RAZORPAY_BASE = "https://api.razorpay.com/v1";
    private static final int MAX_WEBHOOK_BYTES = 1_048_576;
    private static final Set<SubscriptionStatus> ACTIVE_AND_QUEUED =
            Set.of(SubscriptionStatus.ACTIVE, SubscriptionStatus.TRIAL, SubscriptionStatus.QUEUED);

    private final RestClient razorpayClient;
    private final ObjectMapper objectMapper;
    private final PaymentTransactionRepository paymentTxRepo;
    private final RazorpayWebhookEventRepository webhookEventRepo;
    private final CouponRepository couponRepository;
    private final CouponRedemptionRepository couponRedemptionRepository;
    private final OwnerSubscriptionRepository ownerSubscriptionRepo;
    private final SubscriptionAndCouponService subscriptionAndCouponService;

    private final String keyId;
    private final String keySecret;
    private final String webhookSecret;

    public RazorpayBillingService(
            ObjectMapper objectMapper,
            PaymentTransactionRepository paymentTxRepo,
            RazorpayWebhookEventRepository webhookEventRepo,
            CouponRepository couponRepository,
            CouponRedemptionRepository couponRedemptionRepository,
            OwnerSubscriptionRepository ownerSubscriptionRepo,
            @Lazy SubscriptionAndCouponService subscriptionAndCouponService,
            @Value("${app.razorpay.key-id:}") String keyId,
            @Value("${app.razorpay.key-secret:}") String keySecret,
            @Value("${app.razorpay.webhook-secret:}") String webhookSecret
    ) {
        this.objectMapper = objectMapper;
        this.paymentTxRepo = paymentTxRepo;
        this.webhookEventRepo = webhookEventRepo;
        this.couponRepository = couponRepository;
        this.couponRedemptionRepository = couponRedemptionRepository;
        this.ownerSubscriptionRepo = ownerSubscriptionRepo;
        this.subscriptionAndCouponService = subscriptionAndCouponService;
        this.keyId = keyId != null ? keyId.trim() : "";
        this.keySecret = keySecret != null ? keySecret.trim() : "";
        this.webhookSecret = webhookSecret != null ? webhookSecret.trim() : "";

        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(Duration.ofSeconds(10));
        factory.setReadTimeout(Duration.ofSeconds(20));
        factory.setChunkSize(0);

        String basicAuth = Base64.getEncoder()
                .encodeToString((this.keyId + ":" + this.keySecret).getBytes(StandardCharsets.UTF_8));

        this.razorpayClient = RestClient.builder()
                .baseUrl(RAZORPAY_BASE)
                .requestFactory(factory)
                .defaultHeader("Authorization", "Basic " + basicAuth)
                .build();
    }

    public String getKeyId() {
        return keyId;
    }

    public PaymentTransaction createOrderForTransaction(
            Long ownerId,
            Long planId,
            String billingCycle,
            String couponCode,
            BigDecimal payableInr
    ) {
        if (keyId.isBlank() || keySecret.isBlank()) {
            throw new IllegalStateException("Razorpay credentials are not configured");
        }
        if (ownerId == null || ownerId <= 0) {
            throw new IllegalArgumentException("Valid ownerId is required");
        }
        if (planId == null || planId <= 0) {
            throw new IllegalArgumentException("Valid planId is required");
        }
        if (payableInr == null || payableInr.compareTo(BigDecimal.ZERO) <= 0) {
            throw new IllegalArgumentException("Payable amount must be greater than ₹0");
        }

        BigDecimal normalizedAmount = payableInr.setScale(2, RoundingMode.HALF_UP);
        long amountPaise = toPaiseExact(normalizedAmount);
        String cycle = normalizeCycle(billingCycle);
        String cleanCoupon = normalizeCoupon(couponCode);

        MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
        form.add("amount", String.valueOf(amountPaise));
        form.add("currency", "INR");
        form.add("receipt", "owner_" + ownerId + "_" + System.currentTimeMillis());
        form.add("notes[ownerId]", String.valueOf(ownerId));
        form.add("notes[planId]", String.valueOf(planId));
        form.add("notes[billingCycle]", cycle);
        if (cleanCoupon != null) {
            form.add("notes[couponCode]", cleanCoupon);
        }

        JsonNode orderJson = razorpayClient.post()
                .uri("/orders")
                .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                .body(form)
                .retrieve()
                .body(JsonNode.class);

        if (orderJson == null || orderJson.path("id").asText("").isBlank()) {
            throw new IllegalStateException("Razorpay order creation returned empty id");
        }

        String orderId = orderJson.path("id").asText().trim();
        return paymentTxRepo.save(PaymentTransaction.builder()
                .ownerId(ownerId)
                .planId(planId)
                .billingCycle(cycle)
                .couponCode(cleanCoupon)
                .amountInr(normalizedAmount)
                .gatewayOrderId(orderId)
                .status("PENDING")
                .createdAt(Instant.now())
                .updatedAt(Instant.now())
                .build());
    }

    @Transactional
    public PaymentTransaction verifyAndActivateCheckout(
            Long ownerId,
            String razorpayOrderId,
            String razorpayPaymentId,
            String razorpaySignature
    ) {
        if (keySecret.isBlank()) {
            throw new IllegalStateException("Razorpay key secret is not configured");
        }
        if (ownerId == null || razorpayOrderId == null || razorpayOrderId.isBlank()
                || razorpayPaymentId == null || razorpayPaymentId.isBlank()) {
            throw new IllegalArgumentException("Missing Razorpay verification fields");
        }

        String cleanOrderId = razorpayOrderId.trim();
        String cleanPaymentId = razorpayPaymentId.trim();

        if (!verifyHmacHex(cleanOrderId + "|" + cleanPaymentId, keySecret, razorpaySignature)) {
            throw new SecurityException("Invalid Razorpay payment signature");
        }

        PaymentTransaction tx = paymentTxRepo.findByGatewayOrderId(cleanOrderId)
                .orElseThrow(() -> new IllegalArgumentException("Order not found: " + cleanOrderId));

        if (!ownerId.equals(tx.getOwnerId())) {
            throw new SecurityException("Order does not belong to authenticated owner");
        }

        if (isRefunded(tx.getStatus())) {
            throw new IllegalStateException("Order has already been refunded");
        }
        if (isSettled(tx.getStatus())) {
            attachPaymentRefsToSubscription(tx, cleanPaymentId);
            return tx;
        }

        tx.setGatewayPaymentId(cleanPaymentId);
        tx.setStatus("PAID");
        tx.setUpdatedAt(Instant.now());
        PaymentTransaction saved = paymentTxRepo.save(tx);

        grantOrQueueSubscriptionAndConsumeCoupon(saved, "Razorpay checkout verified: " + cleanPaymentId);
        return saved;
    }

    public JsonNode createRefund(String paymentId, BigDecimal amountInr, String notesReason) {
        if (keyId.isBlank() || keySecret.isBlank()) {
            throw new IllegalStateException("Razorpay credentials are not configured");
        }
        if (paymentId == null || paymentId.isBlank()) {
            throw new IllegalArgumentException("paymentId is required for refund");
        }
        MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
        if (amountInr != null && amountInr.compareTo(BigDecimal.ZERO) > 0) {
            form.add("amount", String.valueOf(toPaiseExact(amountInr)));
        }
        if (notesReason != null && !notesReason.isBlank()) {
            form.add("notes[reason]", notesReason.trim());
        }
        return razorpayClient.post()
                .uri("/payments/{paymentId}/refund", paymentId.trim())
                .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                .body(form)
                .retrieve()
                .body(JsonNode.class);
    }

    public JsonNode fetchRefund(String paymentId, String refundId) {
        if (keyId.isBlank() || keySecret.isBlank()) {
            throw new IllegalStateException("Razorpay credentials are not configured");
        }
        return razorpayClient.get()
                .uri("/payments/{paymentId}/refunds/{refundId}", paymentId.trim(), refundId.trim())
                .retrieve()
                .body(JsonNode.class);
    }

    @Transactional
    public Map<String, Object> processWebhook(byte[] rawBody, String signatureHeader) {
        if (webhookSecret.isBlank()) {
            throw new IllegalStateException("Razorpay webhook secret is not configured");
        }
        if (rawBody == null || rawBody.length == 0 || rawBody.length > MAX_WEBHOOK_BYTES) {
            throw new IllegalArgumentException("Invalid webhook payload size");
        }

        String payloadText = new String(rawBody, StandardCharsets.UTF_8);
        if (!verifyHmacHex(payloadText, webhookSecret, signatureHeader)) {
            throw new SecurityException("Invalid Razorpay webhook signature");
        }

        JsonNode root;
        try {
            root = objectMapper.readTree(rawBody);
        } catch (Exception e) {
            throw new IllegalArgumentException("Malformed webhook JSON", e);
        }

        String eventId = root.path("event_id").asText("").trim();
        String eventType = root.path("event").asText("").trim();
        JsonNode paymentEntity = root.path("payload").path("payment").path("entity");
        JsonNode orderEntity = root.path("payload").path("order").path("entity");
        JsonNode refundEntity = root.path("payload").path("refund").path("entity");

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
        long amountPaise = paymentEntity.has("amount")
                ? paymentEntity.path("amount").asLong(-1L)
                : orderEntity.path("amount").asLong(-1L);
        String currency = firstNonBlank(
                paymentEntity.path("currency").asText(""),
                orderEntity.path("currency").asText("")
        );

        if (eventId.isBlank()) {
            eventId = sha256Hex(eventType + ":" + orderId + ":" + paymentId + ":" + refundId + ":" + payloadText);
        }
        if (webhookEventRepo.existsByEventId(eventId)) {
            return Map.of("status", "duplicate_ignored", "eventId", eventId);
        }

        Optional<PaymentTransaction> txOpt = !orderId.isBlank()
                ? paymentTxRepo.findByGatewayOrderId(orderId)
                : Optional.empty();

        if (eventType.startsWith("refund.")) {
            String mappedState = switch (eventType) {
                case "refund.processed" -> "REFUNDED";
                case "refund.failed" -> "FAILED";
                default -> "PROCESSING";
            };
            if ("refund.processed".equals(eventType)) {
                txOpt.ifPresent(tx -> {
                    tx.setStatus("REFUNDED");
                    tx.setUpdatedAt(Instant.now());
                    paymentTxRepo.save(tx);
                });
            }
            reconcileRefundOnSubscription(paymentId, refundId, refundAmountPaise, mappedState);
        } else if (txOpt.isPresent()) {
            PaymentTransaction tx = txOpt.get();
            switch (eventType) {
                case "payment.captured", "order.paid" -> {
                    if (isRefunded(tx.getStatus()) || isSettled(tx.getStatus())) {
                        break;
                    }
                    if (!currency.isBlank() && !"INR".equalsIgnoreCase(currency)) {
                        throw new SecurityException("Unexpected webhook currency: " + currency);
                    }
                    if (amountPaise >= 0 && tx.getAmountInr() != null && amountPaise != toPaiseExact(tx.getAmountInr())) {
                        throw new SecurityException("Webhook amount mismatch for order " + orderId);
                    }
                    if (!paymentId.isBlank()) {
                        tx.setGatewayPaymentId(paymentId);
                    }
                    tx.setStatus("PAID");
                    tx.setUpdatedAt(Instant.now());
                    paymentTxRepo.save(tx);
                    grantOrQueueSubscriptionAndConsumeCoupon(tx, "Razorpay webhook " + eventType + ": " + paymentId);
                }
                case "payment.failed" -> {
                    if (!isSettled(tx.getStatus()) && !isRefunded(tx.getStatus())) {
                        if (!paymentId.isBlank()) {
                            tx.setGatewayPaymentId(paymentId);
                        }
                        tx.setStatus("FAILED");
                        tx.setUpdatedAt(Instant.now());
                        paymentTxRepo.save(tx);
                    }
                }
                default -> log.info("Unhandled Razorpay webhook event: {}", eventType);
            }
        }

        webhookEventRepo.save(RazorpayWebhookEvent.builder()
                .eventId(eventId)
                .eventType(eventType)
                .orderId(orderId.isBlank() ? null : orderId)
                .paymentId(paymentId.isBlank() ? null : paymentId)
                .status("PROCESSED")
                .build());

        return Map.of("status", "processed", "eventId", eventId, "event", eventType);
    }

    private void reconcileRefundOnSubscription(
            String paymentId,
            String refundId,
            long refundAmountPaise,
            String refundStatus
    ) {
        Optional<OwnerSubscription> subOpt = Optional.empty();
        if (!refundId.isBlank()) {
            subOpt = ownerSubscriptionRepo.findByRefundId(refundId);
        }
        if (subOpt.isEmpty() && !paymentId.isBlank()) {
            subOpt = ownerSubscriptionRepo.findByRazorpayPaymentId(paymentId);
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
            ownerSubscriptionRepo.save(sub);
        });
    }

    private void grantOrQueueSubscriptionAndConsumeCoupon(PaymentTransaction tx, String note) {
        String cycle = normalizeCycle(tx.getBillingCycle());
        int days = "ANNUAL".equals(cycle) ? 365 : 30;
        boolean hasActive = subscriptionAndCouponService.hasActiveSubscription(tx.getOwnerId());
        SubscriptionStatus targetStatus = hasActive ? SubscriptionStatus.QUEUED : SubscriptionStatus.ACTIVE;

        OwnerSubscription savedSub = subscriptionAndCouponService.grantOrUpdateSubscription(
                tx.getOwnerId(), tx.getPlanId(), cycle, days, targetStatus, tx.getAmountInr(), note
        );

        if (savedSub != null) {
            savedSub.setRazorpayOrderId(tx.getGatewayOrderId());
            if (tx.getGatewayPaymentId() != null && !tx.getGatewayPaymentId().isBlank()) {
                savedSub.setRazorpayPaymentId(tx.getGatewayPaymentId());
                savedSub.setLastPaymentReference(tx.getGatewayPaymentId());
            }
            savedSub.setAmountPaidInr(tx.getAmountInr());
            ownerSubscriptionRepo.save(savedSub);
        }

        String couponCode = normalizeCoupon(tx.getCouponCode());
        if (couponCode != null) {
            Coupon coupon = couponRepository.findByCodeIgnoreCase(couponCode).orElse(null);
            if (coupon == null) return;
            if (couponRedemptionRepository.existsByCouponIdAndOwnerId(coupon.getId(), tx.getOwnerId())
                    || couponRedemptionRepository.existsByCouponCodeIgnoreCaseAndOwnerId(couponCode, tx.getOwnerId())) {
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
                return;
            }
            couponRepository.consumeCouponAtomically(couponCode);
        }
    }

    private void attachPaymentRefsToSubscription(PaymentTransaction tx, String paymentId) {
        if (tx.getOwnerId() == null) return;
        ownerSubscriptionRepo.findFirstByOwnerIdAndStatusInOrderByEndsAtDesc(tx.getOwnerId(), ACTIVE_AND_QUEUED)
                .ifPresent(sub -> {
                    boolean changed = false;
                    if (sub.getRazorpayOrderId() == null && tx.getGatewayOrderId() != null) {
                        sub.setRazorpayOrderId(tx.getGatewayOrderId());
                        changed = true;
                    }
                    if (sub.getRazorpayPaymentId() == null && paymentId != null && !paymentId.isBlank()) {
                        sub.setRazorpayPaymentId(paymentId);
                        sub.setLastPaymentReference(paymentId);
                        changed = true;
                    }
                    if (changed) {
                        sub.setUpdatedAt(Instant.now());
                        ownerSubscriptionRepo.save(sub);
                    }
                });
    }

    private static long toPaiseExact(BigDecimal amountInr) {
        return amountInr.setScale(2, RoundingMode.HALF_UP)
                .multiply(BigDecimal.valueOf(100))
                .setScale(0, RoundingMode.HALF_UP)
                .longValueExact();
    }

    private static String normalizeCoupon(String couponCode) {
        if (couponCode == null || couponCode.isBlank()) return null;
        return couponCode.trim().toUpperCase(Locale.ROOT);
    }

    private static boolean isSettled(String status) {
        if (status == null) return false;
        String s = status.trim().toUpperCase(Locale.ROOT);
        return "PAID".equals(s) || "CAPTURED".equals(s) || "SUCCESS".equals(s);
    }

    private static boolean isRefunded(String status) {
        return status != null && "REFUNDED".equals(status.trim().toUpperCase(Locale.ROOT));
    }

    private static String normalizeCycle(String billingCycle) {
        if (billingCycle == null || billingCycle.isBlank()) return "MONTHLY";
        String c = billingCycle.trim().toUpperCase(Locale.ROOT);
        return ("YEARLY".equals(c) || "ANNUAL".equals(c)) ? "ANNUAL" : "MONTHLY";
    }

    private static boolean verifyHmacHex(String data, String secret, String expectedHex) {
        if (secret == null || secret.isBlank() || expectedHex == null || expectedHex.isBlank()) return false;
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            byte[] computed = mac.doFinal(data.getBytes(StandardCharsets.UTF_8));
            String computedHex = toHex(computed);
            return MessageDigest.isEqual(
                    computedHex.toLowerCase(Locale.ROOT).getBytes(StandardCharsets.UTF_8),
                    expectedHex.trim().toLowerCase(Locale.ROOT).getBytes(StandardCharsets.UTF_8)
            );
        } catch (Exception e) {
            return false;
        }
    }

    private static String sha256Hex(String input) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            return toHex(md.digest(input.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private static String toHex(byte[] bytes) {
        StringBuilder sb = new StringBuilder(bytes.length * 2);
        for (byte b : bytes) {
            sb.append(Character.forDigit((b >>> 4) & 0xF, 16));
            sb.append(Character.forDigit(b & 0xF, 16));
        }
        return sb.toString();
    }

    private static String firstNonBlank(String a, String b) {
        if (a != null && !a.isBlank()) return a.trim();
        if (b != null && !b.isBlank()) return b.trim();
        return "";
    }
}
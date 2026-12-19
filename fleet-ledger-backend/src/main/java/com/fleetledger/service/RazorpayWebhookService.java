package com.fleetledger.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fleetledger.model.PaymentTransaction;
import com.fleetledger.model.SubscriptionStatus;
import com.fleetledger.repository.PaymentTransactionRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.HexFormat;
import java.util.Optional;

@Slf4j
@Service
@RequiredArgsConstructor
public class RazorpayWebhookService {

    private final PaymentTransactionRepository transactionRepository;
    private final SubscriptionAndCouponService subscriptionService;
    private final ObjectMapper objectMapper;

    @Value("${app.razorpay.webhook-secret}")
    private String webhookSecret;

    public boolean verifySignature(String rawPayload, String providedSignature) {
        if (rawPayload == null || providedSignature == null || providedSignature.isBlank()) {
            return false;
        }
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(webhookSecret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            String expected = HexFormat.of().formatHex(mac.doFinal(rawPayload.getBytes(StandardCharsets.UTF_8)));
            return MessageDigest.isEqual(
                    expected.getBytes(StandardCharsets.UTF_8),
                    providedSignature.trim().getBytes(StandardCharsets.UTF_8)
            );
        } catch (Exception e) {
            log.error("Failed to verify Razorpay signature", e);
            return false;
        }
    }

    @Transactional
    public void processEvent(String rawPayload) throws Exception {
        JsonNode root = objectMapper.readTree(rawPayload);
        String event = root.path("event").asText("");
        log.info("Received payment webhook event: {}", event);

        if ("payment.captured".equals(event)) {
            JsonNode paymentEntity = root.path("payload").path("payment").path("entity");
            String orderId = paymentEntity.path("order_id").asText("");
            String paymentId = paymentEntity.path("id").asText("");

            if (transactionRepository.findByGatewayPaymentId(paymentId).isPresent()) {
                return; // Idempotent check
            }

            Optional<PaymentTransaction> txOpt = transactionRepository.findByGatewayOrderId(orderId);
            if (txOpt.isPresent()) {
                PaymentTransaction tx = txOpt.get();
                tx.setGatewayPaymentId(paymentId);
                tx.setStatus("CAPTURED");
                tx.setUpdatedAt(Instant.now());
                transactionRepository.save(tx);

                int days = "ANNUAL".equalsIgnoreCase(tx.getBillingCycle()) ? 365 : 30;
                subscriptionService.grantOrUpdateSubscription(
                        tx.getOwnerId(), tx.getPlanId(), tx.getBillingCycle(),
                        days, SubscriptionStatus.ACTIVE, tx.getAmountInr(),
                        "Razorpay payment captured: " + paymentId
                );
                subscriptionService.incrementCouponUsage(tx.getCouponCode());
            }
        }
    }
}

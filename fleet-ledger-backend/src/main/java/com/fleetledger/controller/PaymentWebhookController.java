package com.fleetledger.controller;

import com.fleetledger.service.RazorpayWebhookService;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.nio.charset.StandardCharsets;
import java.util.Map;

@RestController
@RequestMapping("/api/webhooks")
public class PaymentWebhookController {

    private static final int MAX_WEBHOOK_BYTES = 1024 * 1024; // 1 MB

    private final RazorpayWebhookService webhookService;

    public PaymentWebhookController(RazorpayWebhookService webhookService) {
        this.webhookService = webhookService;
    }

    @PostMapping(value = "/payments", consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<?> handleRazorpayWebhook(
            @RequestBody(required = false) byte[] rawBody,
            @RequestHeader(value = "X-Razorpay-Signature", required = false) String signature
    ) {
        if (signature == null || signature.isBlank()) {
            return jsonError(HttpStatus.UNAUTHORIZED, "Missing webhook signature");
        }
        if (rawBody == null || rawBody.length == 0) {
            return jsonError(HttpStatus.BAD_REQUEST, "Empty webhook payload");
        }
        if (rawBody.length > MAX_WEBHOOK_BYTES) {
            return jsonError(HttpStatus.PAYLOAD_TOO_LARGE, "Webhook payload too large");
        }

        String rawPayload = new String(rawBody, StandardCharsets.UTF_8);
        try {
            if (!webhookService.verifySignature(rawPayload, signature.trim())) {
                return jsonError(HttpStatus.UNAUTHORIZED, "Invalid webhook signature");
            }
            webhookService.processEvent(rawPayload);
            return ResponseEntity.ok()
                    .cacheControl(CacheControl.noStore())
                    .header("X-Content-Type-Options", "nosniff")
                    .body(Map.of("status", "processed"));
        } catch (SecurityException ex) {
            return jsonError(HttpStatus.UNAUTHORIZED, "Invalid webhook signature");
        } catch (IllegalArgumentException ex) {
            String msg = (ex.getMessage() != null && !ex.getMessage().isBlank())
                    ? ex.getMessage()
                    : "Invalid webhook payload";
            return jsonError(HttpStatus.BAD_REQUEST, msg);
        } catch (IllegalStateException ex) {
            return jsonError(HttpStatus.SERVICE_UNAVAILABLE, "Webhook service not configured");
        } catch (Exception ex) {
            return jsonError(HttpStatus.INTERNAL_SERVER_ERROR, "Webhook processing failed");
        }
    }

    private static ResponseEntity<?> jsonError(HttpStatus status, String message) {
        return ResponseEntity.status(status)
                .cacheControl(CacheControl.noStore())
                .header("X-Content-Type-Options", "nosniff")
                .body(Map.of("error", message));
    }
}
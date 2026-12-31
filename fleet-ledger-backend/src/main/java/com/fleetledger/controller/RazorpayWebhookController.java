package com.fleetledger.controller;

import com.fleetledger.service.RazorpayBillingService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

@Slf4j
@RestController
@RequestMapping("/api/webhooks")
public class RazorpayWebhookController {

    private static final int MAX_WEBHOOK_BYTES = 1024 * 1024; // 1 MB

    private final RazorpayBillingService razorpayBillingService;

    public RazorpayWebhookController(RazorpayBillingService razorpayBillingService) {
        this.razorpayBillingService = razorpayBillingService;
    }

    @PostMapping(
            value = "/razorpay",
            consumes = {MediaType.APPLICATION_JSON_VALUE, MediaType.ALL_VALUE},
            produces = MediaType.APPLICATION_JSON_VALUE
    )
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

        try {
            Map<String, Object> result = razorpayBillingService.processWebhook(rawBody, signature.trim());
            return ResponseEntity.ok()
                    .cacheControl(CacheControl.noStore())
                    .header("X-Content-Type-Options", "nosniff")
                    .body(result);
        } catch (SecurityException e) {
            log.warn("Rejected Razorpay webhook due to signature/validation error: {}", e.getMessage());
            return jsonError(HttpStatus.UNAUTHORIZED, "Invalid webhook signature");
        } catch (IllegalArgumentException e) {
            String msg = (e.getMessage() != null && !e.getMessage().isBlank())
                    ? e.getMessage()
                    : "Invalid webhook payload";
            return jsonError(HttpStatus.BAD_REQUEST, msg);
        } catch (IllegalStateException e) {
            log.error("Razorpay webhook service unavailable: {}", e.getMessage());
            return jsonError(HttpStatus.SERVICE_UNAVAILABLE, "Webhook service not configured");
        } catch (Exception e) {
            log.error("Unexpected error processing Razorpay webhook", e);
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
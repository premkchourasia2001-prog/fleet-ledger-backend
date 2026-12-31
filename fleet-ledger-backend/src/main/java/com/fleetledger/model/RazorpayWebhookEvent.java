package com.fleetledger.model;

import jakarta.persistence.*;
import lombok.*;

import java.time.Instant;

@Entity
@Table(
        name = "razorpay_webhook_events",
        indexes = @Index(name = "idx_rzp_webhook_event_id", columnList = "eventId", unique = true)
)
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class RazorpayWebhookEvent {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, unique = true, length = 128)
    private String eventId;

    @Column(nullable = false, length = 80)
    private String eventType;

    @Column(length = 128)
    private String orderId;

    @Column(length = 128)
    private String paymentId;

    @Column(nullable = false, length = 32)
    @Builder.Default
    private String status = "PROCESSED";

    @Column(nullable = false, updatable = false)
    @Builder.Default
    private Instant receivedAt = Instant.now();
}
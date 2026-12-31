package com.fleetledger.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.Instant;

@Entity
@Table(
        name = "owner_subscriptions",
        indexes = {
                @Index(name = "idx_owner_sub_owner_status", columnList = "owner_id,status"),
                @Index(name = "idx_owner_sub_status_ends", columnList = "status,ends_at"),
                @Index(name = "idx_owner_sub_owner_starts", columnList = "owner_id,starts_at"),
                @Index(name = "idx_owner_sub_refund_id", columnList = "refund_id")
        }
)
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class OwnerSubscription {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "owner_id", nullable = false)
    private Long ownerId;

    @ManyToOne(fetch = FetchType.EAGER, optional = false)
    @JoinColumn(name = "plan_id", nullable = false)
    private SubscriptionPlan plan;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 30)
    private SubscriptionStatus status;

    @Column(name = "billing_cycle", nullable = false, length = 20)
    @Builder.Default
    private String billingCycle = "MONTHLY";

    @Column(name = "locked_price_inr", nullable = false, precision = 10, scale = 2)
    @Builder.Default
    private BigDecimal lockedPriceInr = BigDecimal.ZERO;

    @Column(name = "amount_paid_inr", precision = 10, scale = 2)
    private BigDecimal amountPaidInr;

    @Column(name = "coupon_code", length = 60)
    private String couponCode;

    @Column(name = "starts_at", nullable = false)
    private Instant startsAt;

    @Column(name = "ends_at", nullable = false)
    private Instant endsAt;

    @Column(name = "grace_until")
    private Instant graceUntil;

    @Column(name = "gateway_subscription_id", length = 120)
    private String gatewaySubscriptionId;

    @Column(name = "razorpay_order_id", length = 120)
    private String razorpayOrderId;

    @Column(name = "razorpay_payment_id", length = 120)
    private String razorpayPaymentId;

    @Column(name = "last_payment_reference", length = 120)
    private String lastPaymentReference;

    @Column(name = "refund_id", length = 120)
    private String refundId;

    @Column(name = "refund_status", length = 30)
    private String refundStatus;

    @Column(name = "refund_amount_inr", precision = 10, scale = 2)
    private BigDecimal refundAmountInr;

    @Column(name = "refund_updated_at")
    private Instant refundUpdatedAt;

    @Column(name = "cancelled_at")
    private Instant cancelledAt;

    @Column(name = "cancellation_reason", length = 300)
    private String cancellationReason;

    @Column(name = "admin_note", length = 300)
    private String adminNote;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @PrePersist
    protected void onCreate() {
        Instant now = Instant.now();
        if (createdAt == null) {
            createdAt = now;
        }
        if (updatedAt == null) {
            updatedAt = now;
        }
        if (lockedPriceInr == null) {
            lockedPriceInr = BigDecimal.ZERO;
        }
        if (amountPaidInr == null) {
            amountPaidInr = lockedPriceInr;
        }
        if (billingCycle == null || billingCycle.isBlank()) {
            billingCycle = "MONTHLY";
        }
    }

    @PreUpdate
    protected void onUpdate() {
        updatedAt = Instant.now();
        if (lockedPriceInr == null) {
            lockedPriceInr = BigDecimal.ZERO;
        }
    }
}
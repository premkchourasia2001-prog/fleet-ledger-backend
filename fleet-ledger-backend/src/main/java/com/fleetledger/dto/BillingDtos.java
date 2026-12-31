package com.fleetledger.dto;

import java.math.BigDecimal;
import java.time.Instant;

public final class BillingDtos {

    private BillingDtos() {
    }

    public record CancelQueuedPlanRequest(
            String reason
    ) {
    }

    public record SubscriptionHistoryDto(
            Long id,
            Long subscriptionId,
            Long planId,
            String planName,
            String billingCycle,
            String status,
            Instant startsAt,
            Instant endsAt,
            BigDecimal amountPaidInr,
            String couponCode,
            Integer maxVehicles,
            Integer maxDrivers,
            String razorpayOrderId,
            String refundStatus,
            BigDecimal refundAmountInr,
            String refundId,
            Instant refundUpdatedAt
    ) {
    }

    public record RefundStatusDto(
            Long subscriptionId,
            String subscriptionStatus,
            String refundStatus,
            BigDecimal refundAmountInr,
            String refundId,
            String razorpayPaymentId,
            Instant updatedAt
    ) {
    }

    public record CancelQueuedPlanResponse(
            Long subscriptionId,
            String status,
            String refundStatus,
            BigDecimal refundAmountInr,
            String refundId,
            Instant cancelledAt
    ) {
    }
}
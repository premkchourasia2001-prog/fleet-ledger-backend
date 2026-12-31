package com.fleetledger.model;

import java.math.BigDecimal;
import java.time.Instant;

public record UpdateTripRequest(
        String origin,
        String destination,
        Long vehicleId,
        Long driverId,
        String status,
        BigDecimal advanceGiven,
        BigDecimal freightAmount,
        Instant scheduledStartAt,
        String notes
) {
    public UpdateTripRequest {
        origin = normalizeTrimmed(origin);
        destination = normalizeTrimmed(destination);
        status = status == null || status.isBlank() ? null : status.trim().toUpperCase();
        notes = notes == null ? null : notes.trim();
    }

    private static String normalizeTrimmed(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        return value.trim();
    }
}
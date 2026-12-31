package com.fleetledger.model;

import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;

import java.time.Instant;
import java.util.Locale;

public record LocationPingRequest(
        @NotNull(message = "tripId is required")
        Long tripId,

        Long vehicleId,

        @NotNull(message = "latitude is required")
        @DecimalMin(value = "-90.0", message = "latitude must be at least -90.0")
        @DecimalMax(value = "90.0", message = "latitude must be at most 90.0")
        Double latitude,

        @NotNull(message = "longitude is required")
        @DecimalMin(value = "-180.0", message = "longitude must be at least -180.0")
        @DecimalMax(value = "180.0", message = "longitude must be at most 180.0")
        Double longitude,

        @PositiveOrZero(message = "speedKmph must be zero or positive")
        Double speedKmph,

        @DecimalMin(value = "0.0", message = "headingDeg must be at least 0.0")
        @DecimalMax(value = "360.0", inclusive = false, message = "headingDeg must be less than 360.0")
        Double headingDeg,

        @PositiveOrZero(message = "accuracyMeters must be zero or positive")
        Double accuracyMeters,

        String source,

        @NotNull(message = "recordedAt is required")
        Instant recordedAt
) {
    public LocationPingRequest {
        if (source != null) {
            String trimmed = source.trim();
            source = trimmed.isEmpty() ? null : trimmed.toUpperCase(Locale.ROOT);
        }
    }

    public boolean hasFiniteCoordinates() {
        return latitude != null
                && longitude != null
                && Double.isFinite(latitude)
                && Double.isFinite(longitude);
    }
}
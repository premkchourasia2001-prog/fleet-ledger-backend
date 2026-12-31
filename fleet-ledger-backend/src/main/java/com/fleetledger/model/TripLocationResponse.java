package com.fleetledger.model;

import java.time.Instant;

public record TripLocationResponse(
        Long tripId,
        Long vehicleId,
        String vehicleNumber,
        Double lat,
        Double lng,
        Double accuracyMeters,
        Double speedKmh,
        Double heading,
        String source,
        Instant recordedAt,
        Long ageSeconds,
        Freshness freshness,
        boolean hasLocation
) {
    public enum Freshness {
        FRESH,      // <= 6 min (5-min ping + 1-min jitter)
        DELAYED,    // <= 15 min
        STALE,      // > 15 min
        UNKNOWN     // no ping recorded yet
    }

    public static Freshness computeFreshness(Long ageSeconds) {
        if (ageSeconds == null) {
            return Freshness.UNKNOWN;
        }
        if (ageSeconds <= 360) {
            return Freshness.FRESH;
        }
        if (ageSeconds <= 900) {
            return Freshness.DELAYED;
        }
        return Freshness.STALE;
    }
}
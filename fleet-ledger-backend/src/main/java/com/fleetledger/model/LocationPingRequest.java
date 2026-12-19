package com.fleetledger.model;

import java.time.Instant;

public record LocationPingRequest(
        Long tripId,
        double latitude,
        double longitude,
        Double speedKmph,
        Double headingDeg,
        Double accuracyMeters,
        Instant recordedAt
) {}
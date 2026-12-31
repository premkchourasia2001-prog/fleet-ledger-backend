package com.fleetledger.model;

import java.time.Instant;

public record PingIngestResult(
        Long tripId,
        Long vehicleId,
        Status status,
        Instant recordedAt
) {
    public enum Status {
        ACCEPTED,
        IGNORED_STALE
    }
}
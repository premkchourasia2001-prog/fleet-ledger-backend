package com.fleetledger.model;

import java.time.Instant;

public record DeleteResponse(
        String entity,
        Long id,
        boolean deleted,
        String message,
        Instant deletedAt
) {
    public DeleteResponse(String entity, Long id, boolean deleted, String message) {
        this(entity, id, deleted, message, Instant.now());
    }

    public static DeleteResponse of(String entity, Long id, String message) {
        return new DeleteResponse(entity, id, true, message, Instant.now());
    }
}
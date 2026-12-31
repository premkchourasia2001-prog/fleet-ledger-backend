package com.fleetledger.security;

import com.fleetledger.model.Role;

import java.util.Locale;
import java.util.Objects;

public record AuthenticatedUser(
        Long id,
        String email,
        Role role,
        Long ownerId
) {
    public AuthenticatedUser {
        Objects.requireNonNull(id, "AuthenticatedUser id must not be null");
        Objects.requireNonNull(role, "AuthenticatedUser role must not be null");
        if (id <= 0) {
            throw new IllegalArgumentException("AuthenticatedUser id must be positive");
        }
        if (email == null || email.isBlank()) {
            throw new IllegalArgumentException("AuthenticatedUser email must not be blank");
        }
        if (ownerId != null && ownerId <= 0) {
            throw new IllegalArgumentException("AuthenticatedUser ownerId must be positive");
        }
        email = email.trim().toLowerCase(Locale.ROOT);
    }

    public Long userId() {
        return id;
    }

    public Long tenantId() {
        return role == Role.DRIVER ? ownerId : id;
    }
}
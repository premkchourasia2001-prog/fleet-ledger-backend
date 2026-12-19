package com.fleetledger.security;

import com.fleetledger.model.Role;

public record AuthenticatedUser(
        Long id,
        String email,
        Role role,
        Long ownerId
) {}

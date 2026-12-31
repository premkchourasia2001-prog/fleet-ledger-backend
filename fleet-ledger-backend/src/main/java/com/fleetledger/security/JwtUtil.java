package com.fleetledger.security;

import com.fleetledger.model.Role;
import com.fleetledger.model.User;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.Jws;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Date;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

@Component
public class JwtUtil {

    private static final String EXPECTED_ISSUER = "fleet-ledger-backend";
    private static final long MIN_EXPIRATION_MS = 60_000L;
    private static final long MAX_CLOCK_SKEW_SECONDS = 120L;

    private final SecretKey signingKey;
    private final long expirationMs;
    private final long clockSkewSeconds;

    public JwtUtil(
            @Value("${app.jwt.secret}") String secret,
            @Value("${app.jwt.expiration-ms:900000}") long expirationMs,
            @Value("${app.jwt.clock-skew-seconds:30}") long clockSkewSeconds
    ) {
        if (secret == null || secret.isBlank()) {
            throw new IllegalStateException("app.jwt.secret must be configured");
        }
        String trimmedSecret = secret.trim();
        byte[] keyBytes = trimmedSecret.getBytes(StandardCharsets.UTF_8);
        if (keyBytes.length < 32) {
            throw new IllegalStateException("app.jwt.secret must be at least 32 bytes (256 bits) for HS256");
        }
        this.signingKey = Keys.hmacShaKeyFor(keyBytes);
        this.expirationMs = Math.max(MIN_EXPIRATION_MS, expirationMs);
        this.clockSkewSeconds = Math.min(MAX_CLOCK_SKEW_SECONDS, Math.max(0L, clockSkewSeconds));
    }

    public String generateToken(User user) {
        if (user == null
                || user.getId() == null
                || user.getId() <= 0
                || user.getEmail() == null
                || user.getEmail().isBlank()
                || user.getRole() == null) {
            throw new IllegalArgumentException("Cannot generate JWT for incomplete user");
        }
        if (user.getOwnerId() != null && user.getOwnerId() <= 0) {
            throw new IllegalArgumentException("Cannot generate JWT with non-positive ownerId");
        }

        Map<String, Object> claims = new HashMap<>();
        claims.put("userId", user.getId());
        claims.put("role", user.getRole().name());
        if (user.getOwnerId() != null) {
            claims.put("ownerId", user.getOwnerId());
        }

        Instant now = Instant.now();
        Date issuedAt = Date.from(now);
        Date expiration = Date.from(now.plusMillis(expirationMs));
        String normalizedEmail = user.getEmail().trim().toLowerCase(Locale.ROOT);

        return Jwts.builder()
                .id(UUID.randomUUID().toString())
                .issuer(EXPECTED_ISSUER)
                .subject(normalizedEmail)
                .claims(claims)
                .issuedAt(issuedAt)
                .expiration(expiration)
                .signWith(signingKey, Jwts.SIG.HS256)
                .compact();
    }

    public AuthenticatedUser parseToken(String token) {
        if (token == null || token.isBlank()) {
            throw new JwtException("Blank JWT token");
        }

        Jws<Claims> jws = Jwts.parser()
                .verifyWith(signingKey)
                .requireIssuer(EXPECTED_ISSUER)
                .clockSkewSeconds(clockSkewSeconds)
                .build()
                .parseSignedClaims(token.trim());

        // Pin HMAC algorithm to HS256 and reject unexpected header parameters
        String alg = jws.getHeader().getAlgorithm();
        if (!Jwts.SIG.HS256.getId().equals(alg)) {
            throw new JwtException("Unexpected JWT algorithm: " + alg);
        }

        Claims claims = jws.getPayload();
        if (claims.getExpiration() == null || claims.getIssuedAt() == null) {
            throw new JwtException("Missing JWT timestamp claims");
        }

        Number userNum = claims.get("userId", Number.class);
        String email = claims.getSubject();
        String roleStr = claims.get("role", String.class);

        if (userNum == null || email == null || email.isBlank() || roleStr == null || roleStr.isBlank()) {
            throw new JwtException("Missing required JWT claims");
        }

        long userId = userNum.longValue();
        if (userId <= 0) {
            throw new JwtException("Invalid userId claim");
        }

        String normalizedRole = roleStr.trim().toUpperCase(Locale.ROOT);
        if (normalizedRole.startsWith("ROLE_")) {
            normalizedRole = normalizedRole.substring(5);
        }

        final Role role;
        try {
            role = Role.valueOf(normalizedRole);
        } catch (IllegalArgumentException ex) {
            throw new JwtException("Invalid role claim: " + roleStr, ex);
        }

        Number ownerNum = claims.get("ownerId", Number.class);
        Long ownerId = null;
        if (ownerNum != null) {
            long parsedOwnerId = ownerNum.longValue();
            if (parsedOwnerId <= 0) {
                throw new JwtException("Invalid ownerId claim");
            }
            ownerId = parsedOwnerId;
        }

        String normalizedEmail = email.trim().toLowerCase(Locale.ROOT);
        return new AuthenticatedUser(userId, normalizedEmail, role, ownerId);
    }
}
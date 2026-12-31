package com.fleetledger.service;

import lombok.RequiredArgsConstructor;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

@Service
@RequiredArgsConstructor
public class RegistrationOtpService {

    private final OtpService otpService;
    private final PasswordEncoder passwordEncoder;

    public record PendingRegistration(
            String name,
            String email,
            String phone,
            String passwordHash,
            String role,
            String ownerId,
            Instant expiresAt
    ) {}

    private final Map<String, PendingRegistration> pendingByEmail = new ConcurrentHashMap<>();

    public String startRegistrationOtp(
            String name,
            String email,
            String phone,
            String rawPassword,
            String role,
            String ownerId) {
        String normalizedEmail = email.trim().toLowerCase();
        String key = "REG:" + normalizedEmail;

        pendingByEmail.put(normalizedEmail, new PendingRegistration(
                name.trim(),
                normalizedEmail,
                phone != null ? phone.trim() : null,
                passwordEncoder.encode(rawPassword),
                role != null ? role.trim().toUpperCase() : "OWNER",
                ownerId,
                Instant.now().plus(10, ChronoUnit.MINUTES)
        ));

        return otpService.sendOtp(key, normalizedEmail, phone);
    }

    public PendingRegistration consumeVerifiedRegistration(String email, String code) {
        String normalizedEmail = email.trim().toLowerCase();
        PendingRegistration pending = pendingByEmail.get(normalizedEmail);
        if (pending == null || Instant.now().isAfter(pending.expiresAt())) {
            pendingByEmail.remove(normalizedEmail);
            throw new IllegalArgumentException("Registration OTP expired or not requested");
        }

        boolean valid = otpService.verifyOtp("REG:" + normalizedEmail, code);
        if (!valid) {
            throw new IllegalArgumentException("Invalid OTP");
        }

        pendingByEmail.remove(normalizedEmail);
        return pending;
    }
}
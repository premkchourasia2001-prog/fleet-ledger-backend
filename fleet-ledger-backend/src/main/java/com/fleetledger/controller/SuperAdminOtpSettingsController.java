package com.fleetledger.controller;

import com.fleetledger.model.OtpChannel;
import com.fleetledger.model.PlatformSettings;
import com.fleetledger.service.OtpService;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/super-admin/settings/otp-channel")
@PreAuthorize("hasRole('SUPER_OWNER')")
@RequiredArgsConstructor
public class SuperAdminOtpSettingsController {

    private final OtpService otpService;

    public record UpdateOtpSettingsRequest(OtpChannel otpChannel, Integer otpExpiryMinutes, Integer maxResendPerHour) {}

    @GetMapping
    public PlatformSettings getOtpSettings() {
        return otpService.getSettings();
    }

    @PutMapping
    public PlatformSettings updateOtpSettings(@RequestBody UpdateOtpSettingsRequest req) {
        if (req == null) {
            throw new IllegalArgumentException("OTP settings payload is required");
        }
        int expiry = req.otpExpiryMinutes() != null ? req.otpExpiryMinutes() : 5;
        int maxResend = req.maxResendPerHour() != null ? req.maxResendPerHour() : 5;
        if (expiry <= 0 || expiry > 60) {
            throw new IllegalArgumentException("otpExpiryMinutes must be between 1 and 60");
        }
        if (maxResend <= 0 || maxResend > 100) {
            throw new IllegalArgumentException("maxResendPerHour must be between 1 and 100");
        }
        return otpService.updateSettings(req.otpChannel(), expiry, maxResend);
    }
}
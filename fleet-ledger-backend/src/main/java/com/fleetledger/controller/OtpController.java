package com.fleetledger.controller;

import com.fleetledger.service.OtpService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@RestController
@RequestMapping("/api/auth/otp")
@RequiredArgsConstructor
public class OtpController {

    private final OtpService otpService;

    public record SendOtpRequest(String identifier, String email, String phone) {}
    public record VerifyOtpRequest(String identifier, String code) {}

    @PostMapping("/send")
    public ResponseEntity<?> send(@RequestBody SendOtpRequest req) {
        String key = (req.identifier() != null && !req.identifier().isBlank())
                ? req.identifier().trim()
                : (req.email() != null && !req.email().isBlank() ? req.email().trim() : req.phone().trim());
        String channelUsed = otpService.sendOtp(key, req.email(), req.phone());
        return ResponseEntity.ok(Map.of("sent", true, "channel", channelUsed, "identifier", key));
    }

    @PostMapping("/verify")
    public ResponseEntity<?> verify(@RequestBody VerifyOtpRequest req) {
        boolean valid = otpService.verifyOtp(req.identifier().trim(), req.code());
        return ResponseEntity.ok(Map.of("verified", valid));
    }
}
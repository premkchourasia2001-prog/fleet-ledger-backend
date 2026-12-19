package com.fleetledger.controller;

import com.fleetledger.model.LocationPingRequest;
import com.fleetledger.service.LiveTrackingService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/driver/location")
@RequiredArgsConstructor
public class DriverLocationController {

    private final LiveTrackingService trackingService;

    @PostMapping
    public ResponseEntity<?> pushLocation(
            Authentication authentication,
            @RequestBody LocationPingRequest req) {
        String driverKey = authentication != null ? authentication.getName() : "anonymous";
        return ResponseEntity.ok(trackingService.recordPing(driverKey, req));
    }

    @PostMapping("/batch")
    public ResponseEntity<?> pushBatch(
            Authentication authentication,
            @RequestBody List<LocationPingRequest> pings) {
        String driverKey = authentication != null ? authentication.getName() : "anonymous";
        return ResponseEntity.ok(trackingService.recordBatch(driverKey, pings));
    }
}
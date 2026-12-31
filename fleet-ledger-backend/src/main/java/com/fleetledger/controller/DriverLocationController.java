package com.fleetledger.controller;

import com.fleetledger.model.PingIngestResult;
import com.fleetledger.model.LocationPingRequest;
import com.fleetledger.service.LiveTrackingService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;

@RestController
@RequestMapping("/api/driver/location")
@RequiredArgsConstructor
public class DriverLocationController {

    private static final int MAX_BATCH_SIZE = 100;

    private final LiveTrackingService trackingService;

    @PostMapping
    @PreAuthorize("hasRole('DRIVER')")
    public ResponseEntity<PingIngestResult> pushLocation(
            Authentication authentication,
            @Valid @RequestBody LocationPingRequest req) {
        if (authentication == null || !authentication.isAuthenticated()) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Authentication required");
        }
        PingIngestResult result = trackingService.recordPing(authentication, req);
        return ResponseEntity.ok(result);
    }

    @PostMapping("/batch")
    @PreAuthorize("hasRole('DRIVER')")
    public ResponseEntity<List<PingIngestResult>> pushBatch(
            Authentication authentication,
            @Valid @RequestBody List<LocationPingRequest> pings) {
        if (authentication == null || !authentication.isAuthenticated()) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Authentication required");
        }
        if (pings == null || pings.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "pings must not be empty");
        }
        if (pings.size() > MAX_BATCH_SIZE) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Batch size exceeds limit of " + MAX_BATCH_SIZE
            );
        }
        List<PingIngestResult> results = trackingService.recordBatch(authentication, pings);
        return ResponseEntity.ok(results);
    }
}
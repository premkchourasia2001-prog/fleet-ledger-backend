package com.fleetledger.service;

import com.fleetledger.model.LocationPingRequest;
import com.fleetledger.model.PingIngestResult;
import com.fleetledger.model.Role;
import com.fleetledger.model.Trip;
import com.fleetledger.model.TripLocationResponse;
import com.fleetledger.model.Vehicle;
import com.fleetledger.repository.TripRepository;
import com.fleetledger.repository.VehicleRepository;
import com.fleetledger.security.AuthenticatedUser;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Service
public class LiveTrackingService {

    private static final Duration MAX_FUTURE_SKEW = Duration.ofMinutes(2);

    private final TripRepository tripRepository;
    private final VehicleRepository vehicleRepository;
    private final RealtimeEventService realtimeEventService;

    public LiveTrackingService(
            TripRepository tripRepository,
            VehicleRepository vehicleRepository,
            RealtimeEventService realtimeEventService
    ) {
        this.tripRepository = tripRepository;
        this.vehicleRepository = vehicleRepository;
        this.realtimeEventService = realtimeEventService;
    }

    @Transactional
    public PingIngestResult recordPing(Authentication authentication, LocationPingRequest req) {
        AuthenticatedUser user = requireAuthenticatedUser(authentication);
        return ingestPing(user, req);
    }

    @Transactional
    public List<PingIngestResult> recordBatch(Authentication authentication, List<LocationPingRequest> pings) {
        AuthenticatedUser user = requireAuthenticatedUser(authentication);
        if (pings == null || pings.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "pings list must not be empty");
        }
        List<PingIngestResult> results = new ArrayList<>(pings.size());
        for (LocationPingRequest ping : pings) {
            results.add(ingestPing(user, ping));
        }
        return results;
    }

    @Transactional
    public PingIngestResult ingestPing(AuthenticatedUser user, LocationPingRequest req) {
        validatePing(req);

        Trip trip = tripRepository.findById(req.tripId())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Trip not found"));

        if (trip.getDriverId() == null || !trip.getDriverId().equals(user.id())) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Not assigned to this trip");
        }

        if (trip.getVehicleId() == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Trip has no assigned vehicle");
        }

        Vehicle vehicle = vehicleRepository.findByIdForUpdate(trip.getVehicleId())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Vehicle not found"));

        if (req.vehicleId() != null && !req.vehicleId().equals(vehicle.getId())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Vehicle does not match trip");
        }

        Instant incomingAt = req.recordedAt();
        Instant currentAt = vehicle.getLastRecordedAt();

        // Monotonic guard: only overwrite if incoming recordedAt is strictly newer.
        if (currentAt != null && !incomingAt.isAfter(currentAt)) {
            return new PingIngestResult(
                    trip.getId(),
                    vehicle.getId(),
                    PingIngestResult.Status.IGNORED_STALE,
                    currentAt
            );
        }

        String normalizedSource = normalizeSource(req.source());

        vehicle.setLastLat(req.latitude());
        vehicle.setLastLng(req.longitude());
        vehicle.setLastAccuracyMeters(req.accuracyMeters());
        vehicle.setLastSpeedKmh(req.speedKmph());
        vehicle.setLastHeading(req.headingDeg());
        vehicle.setLastLocationSource(normalizedSource);
        vehicle.setLastRecordedAt(incomingAt);

        Vehicle savedVehicle = vehicleRepository.save(vehicle);

        if (trip.getOwnerId() != null) {
            Map<String, Object> eventPayload = new LinkedHashMap<>();
            eventPayload.put("tripId", trip.getId());
            eventPayload.put("vehicleId", savedVehicle.getId());
            eventPayload.put("driverId", user.id());
            eventPayload.put("latitude", savedVehicle.getLastLat());
            eventPayload.put("longitude", savedVehicle.getLastLng());
            eventPayload.put("accuracyMeters", savedVehicle.getLastAccuracyMeters());
            eventPayload.put("speedKmh", savedVehicle.getLastSpeedKmh());
            eventPayload.put("headingDeg", savedVehicle.getLastHeading());
            eventPayload.put("source", normalizedSource);
            eventPayload.put("recordedAt", incomingAt);
            realtimeEventService.publishToOwner(trip.getOwnerId(), "trip.location", eventPayload);
        }

        return new PingIngestResult(
                trip.getId(),
                savedVehicle.getId(),
                PingIngestResult.Status.ACCEPTED,
                incomingAt
        );
    }

    @Transactional(readOnly = true)
    public TripLocationResponse getLatestTripLocation(Authentication authentication, Long tripId) {
        AuthenticatedUser user = requireAuthenticatedUser(authentication);
        return getLatestTripLocation(user, tripId);
    }

    @Transactional(readOnly = true)
    public TripLocationResponse getLatestTripLocation(AuthenticatedUser user, Long tripId) {
        if (user == null) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Authenticated user principal required");
        }

        Trip trip = tripRepository.findById(tripId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Trip not found"));

        boolean isSuperAdmin = user.role() == Role.SUPER_OWNER || "SUPER_ADMIN".equalsIgnoreCase(user.role().name());
        if (!isSuperAdmin && (trip.getOwnerId() == null || !trip.getOwnerId().equals(user.id()))) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Not authorized for this trip");
        }

        if (trip.getVehicleId() == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Vehicle not assigned to trip");
        }

        Vehicle vehicle = vehicleRepository.findById(trip.getVehicleId())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Vehicle not found"));

        Instant recordedAt = vehicle.getLastRecordedAt();
        if (recordedAt == null || vehicle.getLastLat() == null || vehicle.getLastLng() == null) {
            return new TripLocationResponse(
                    trip.getId(),
                    vehicle.getId(),
                    vehicle.getRegistrationNumber(),
                    null,
                    null,
                    null,
                    null,
                    null,
                    null,
                    recordedAt,
                    null,
                    TripLocationResponse.Freshness.UNKNOWN,
                    false
            );
        }

        long ageSeconds = Math.max(0L, Duration.between(recordedAt, Instant.now()).getSeconds());
        TripLocationResponse.Freshness freshness = TripLocationResponse.computeFreshness(ageSeconds);

        return new TripLocationResponse(
                trip.getId(),
                vehicle.getId(),
                vehicle.getRegistrationNumber(),
                vehicle.getLastLat(),
                vehicle.getLastLng(),
                vehicle.getLastAccuracyMeters(),
                vehicle.getLastSpeedKmh(),
                vehicle.getLastHeading(),
                vehicle.getLastLocationSource(),
                recordedAt,
                ageSeconds,
                freshness,
                true
        );
    }

    private AuthenticatedUser requireAuthenticatedUser(Authentication authentication) {
        if (authentication == null || !(authentication.getPrincipal() instanceof AuthenticatedUser user)) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Authenticated user principal required");
        }
        return user;
    }

    private void validatePing(LocationPingRequest req) {
        if (req == null || req.tripId() == null || req.recordedAt() == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "tripId and recordedAt are required");
        }
        if (!req.hasFiniteCoordinates()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "latitude and longitude must be finite numbers");
        }
        if (req.latitude() < -90.0 || req.latitude() > 90.0) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Latitude out of bounds");
        }
        if (req.longitude() < -180.0 || req.longitude() > 180.0) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Longitude out of bounds");
        }
        if (req.accuracyMeters() != null && req.accuracyMeters() < 0) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "accuracyMeters cannot be negative");
        }
        if (req.speedKmph() != null && req.speedKmph() < 0) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "speedKmph cannot be negative");
        }
        if (req.headingDeg() != null && (req.headingDeg() < 0 || req.headingDeg() >= 360)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "headingDeg must be in [0, 360)");
        }
        Instant maxAllowed = Instant.now().plus(MAX_FUTURE_SKEW);
        if (req.recordedAt().isAfter(maxAllowed)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "recordedAt is too far in the future");
        }
    }

    private String normalizeSource(String source) {
        if (source == null || source.isBlank()) {
            return "GPS";
        }
        return source.trim().toUpperCase();
    }
}
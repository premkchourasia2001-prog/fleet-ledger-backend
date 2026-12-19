package com.fleetledger.service;

import com.fleetledger.model.LocationPingRequest;
import com.fleetledger.model.Trip;
import com.fleetledger.repository.TripRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Service
@RequiredArgsConstructor
public class LiveTrackingService {

    private final TripRepository tripRepository;
    private final RealtimeEventService realtimeEventService;

    @Transactional
    public Map<String, Object> recordPing(String driverIdentifier, LocationPingRequest req) {
        if (req == null || req.tripId() == null) {
            throw new IllegalArgumentException("tripId is required");
        }
        validateCoords(req.latitude(), req.longitude());

        Trip trip = tripRepository.findById(req.tripId())
                .orElseThrow(() -> new IllegalArgumentException("Trip not found: " + req.tripId()));

        Instant timestamp = req.recordedAt() != null ? req.recordedAt() : Instant.now();

        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("driver", driverIdentifier);
        payload.put("tripId", trip.getId());
        payload.put("latitude", req.latitude());
        payload.put("longitude", req.longitude());
        payload.put("speedKmph", req.speedKmph());
        payload.put("headingDeg", req.headingDeg());
        payload.put("accuracyMeters", req.accuracyMeters());
        payload.put("recordedAt", timestamp.toString());

        // If your Trip entity has ownerId / lastLatitude / lastLongitude fields, update them here
        // and publish via RealtimeEventService:
        // realtimeEventService.publishToOwner(trip.getOwnerId(), "trip.location", payload);

        Map<String, Object> ack = new LinkedHashMap<>();
        ack.put("status", "RECORDED");
        ack.put("tripId", trip.getId());
        ack.put("recordedAt", timestamp.toString());
        ack.put("payload", payload);
        return ack;
    }

    @Transactional
    public Map<String, Object> recordBatch(String driverIdentifier, List<LocationPingRequest> pings) {
        int accepted = 0;
        if (pings != null) {
            for (LocationPingRequest ping : pings) {
                recordPing(driverIdentifier, ping);
                accepted++;
            }
        }
        return Map.of("status", "RECORDED", "accepted", accepted);
    }

    private void validateCoords(double lat, double lon) {
        if (lat < -90.0 || lat > 90.0 || lon < -180.0 || lon > 180.0) {
            throw new IllegalArgumentException("Invalid latitude/longitude");
        }
    }
}
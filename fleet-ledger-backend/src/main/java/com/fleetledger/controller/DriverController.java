package com.fleetledger.controller;

import com.fleetledger.model.*;
import com.fleetledger.repository.*;
import com.fleetledger.security.AuthenticatedUser;
import com.fleetledger.service.FileStorageService;
import com.fleetledger.service.OcrExtractionService;
import com.fleetledger.service.RealtimeEventService;
import com.fleetledger.service.RegionalTextNormalizer;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.HashMap;
import java.util.Map;

@RestController
@RequestMapping("/api/driver")
@PreAuthorize("hasAnyRole('DRIVER', 'SUPER_OWNER')")
@RequiredArgsConstructor
public class DriverController {

    private final UserRepository userRepository;
    private final TripRepository tripRepository;
    private final VehicleRepository vehicleRepository;
    private final ExpenseRepository expenseRepository;
    private final FileStorageService fileStorageService;
    private final OcrExtractionService ocrExtractionService;
    private final RealtimeEventService realtimeEventService;

    public record CompleteTripRequest(Long endOdometer, Double latitude, Double longitude) {}

    @GetMapping("/profile")
    public User getProfile(@AuthenticationPrincipal AuthenticatedUser user) {
        return userRepository.findById(user.id())
                .orElseThrow(() -> new IllegalArgumentException("Driver not found"));
    }

    @PostMapping("/profile/photo")
    public Map<String, String> uploadPhoto(
            @AuthenticationPrincipal AuthenticatedUser user,
            @RequestParam("file") MultipartFile file
    ) {
        User driver = userRepository.findById(user.id())
                .orElseThrow(() -> new IllegalArgumentException("Driver not found"));
        String url = fileStorageService.storePhoto(file, "drivers");
        driver.setPhotoUrl(url);
        userRepository.save(driver);
        return Map.of("photoUrl", url);
    }

    @GetMapping("/trips/active")
    public ResponseEntity<?> getActiveTrip(@AuthenticationPrincipal AuthenticatedUser user) {
        return tripRepository.findFirstByDriverIdAndStatusOrderByStartedAtDesc(user.id(), "LIVE")
                .<ResponseEntity<?>>map(ResponseEntity::ok)
                .orElse(ResponseEntity.ok(Map.of("activeTrip", "NONE")));
    }

    @PostMapping("/expenses/voice")
    public Map<String, Object> parseVoiceExpense(
            @RequestParam("transcript") String transcript,
            @RequestParam(value = "latitude", required = false) Double latitude,
            @RequestParam(value = "longitude", required = false) Double longitude
    ) {
        String normalized = RegionalTextNormalizer.normalizeHinglishSpokenNumbers(transcript);
        String category = RegionalTextNormalizer.detectCategoryFromVoice(normalized);
        BigDecimal amount = RegionalTextNormalizer.extractFirstAmount(normalized);
        BigDecimal liters = RegionalTextNormalizer.extractLiters(normalized);

        Map<String, Object> res = new HashMap<>();
        res.put("parsedCategory", category);
        res.put("parsedAmount", amount);
        res.put("parsedLiters", liters);
        res.put("cleanText", normalized);
        res.put("latitude", latitude);
        res.put("longitude", longitude);
        return res;
    }

    @PostMapping("/expenses/scan")
    public Map<String, Object> scanReceipt(
            @AuthenticationPrincipal AuthenticatedUser user,
            @RequestParam("file") MultipartFile file,
            @RequestParam(value = "language", defaultValue = "ENGLISH") String language,
            @RequestParam(value = "tripId", required = false) Long tripId
    ) {
        IndianLanguage lang = IndianLanguage.fromCodeOrName(language);
        String imageUrl = fileStorageService.storePhoto(file, "receipts");
        OcrExtractionService.OcrResult ocr = ocrExtractionService.processReceipt(file, lang);

        return Map.of(
                "receiptImageUrl", imageUrl,
                "languageUsed", lang.name(),
                "tripId", tripId != null ? tripId : 0,
                "ocr", ocr
        );
    }

    @PostMapping("/expenses/manual")
    public Expense addManualExpense(
            @AuthenticationPrincipal AuthenticatedUser user,
            @RequestBody Expense expense
    ) {
        Long ownerId = user.ownerId() != null ? user.ownerId() : user.id();
        expense.setId(null);
        expense.setOwnerId(ownerId);
        expense.setDriverId(user.id());
        Expense saved = expenseRepository.save(expense);
        realtimeEventService.publishToOwner(ownerId, "expense.created", saved);
        return saved;
    }

    @PutMapping("/trips/{tripId}/complete")
    public Trip completeTrip(
            @AuthenticationPrincipal AuthenticatedUser user,
            @PathVariable Long tripId,
            @RequestBody CompleteTripRequest req
    ) {
        Trip trip = tripRepository.findById(tripId)
                .orElseThrow(() -> new IllegalArgumentException("Trip not found"));
        if (user.role() == Role.DRIVER && !trip.getDriverId().equals(user.id())) {
            throw new IllegalArgumentException("Not authorized to complete this trip");
        }
        trip.setEndOdometer(req.endOdometer());
        trip.setLastLatitude(req.latitude());
        trip.setLastLongitude(req.longitude());
        trip.setStatus("COMPLETED");
        trip.setCompletedAt(Instant.now());
        Trip saved = tripRepository.save(trip);

        vehicleRepository.findById(trip.getVehicleId()).ifPresent(v -> {
            v.setStatus("NOT_ASSIGNED");
            vehicleRepository.save(v);
        });

        realtimeEventService.publishToOwner(trip.getOwnerId(), "trip.completed", saved);
        return saved;
    }
}

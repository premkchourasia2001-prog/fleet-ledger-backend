package com.fleetledger.controller;

import com.fleetledger.model.OwnerSubscription;
import com.fleetledger.model.Role;
import com.fleetledger.model.Trip;
import com.fleetledger.model.User;
import com.fleetledger.repository.TripRepository;
import com.fleetledger.repository.UserRepository;
import com.fleetledger.security.JwtUtil;
import com.fleetledger.service.SubscriptionAndCouponService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.web.bind.annotation.*;

import java.util.HashMap;
import java.util.Map;

@RestController
@RequestMapping("/api/auth")
@RequiredArgsConstructor
public class AuthController {

    private final UserRepository userRepository;
    private final TripRepository tripRepository;
    private final PasswordEncoder passwordEncoder;
    private final JwtUtil jwtUtil;
    private final SubscriptionAndCouponService subscriptionService;

    public record RegisterRequest(String name, String email, String phone, String password, Role role, Long ownerId) {}
    public record LoginRequest(String email, String password) {}

    @PostMapping("/register")
    public ResponseEntity<Map<String, Object>> register(@RequestBody RegisterRequest req) {
        if (req.email() == null || req.password() == null || req.name() == null) {
            throw new IllegalArgumentException("name, email, and password are required");
        }
        if (req.role() == Role.SUPER_OWNER) {
            throw new IllegalArgumentException("SUPER_OWNER cannot be registered publicly");
        }
        if (userRepository.existsByEmailIgnoreCase(req.email())) {
            throw new IllegalStateException("Email already registered");
        }

        Role assignedRole = req.role() != null ? req.role() : Role.OWNER;
        if (assignedRole == Role.DRIVER && req.ownerId() == null) {
            throw new IllegalArgumentException("DRIVER registration requires ownerId");
        }

        User user = userRepository.save(User.builder()
                .name(req.name().trim())
                .email(req.email().trim().toLowerCase())
                .phone(req.phone())
                .passwordHash(passwordEncoder.encode(req.password()))
                .role(assignedRole)
                .ownerId(assignedRole == Role.DRIVER ? req.ownerId() : null)
                .active(true)
                .build());

        if (assignedRole == Role.OWNER) {
            subscriptionService.startTrialForNewOwner(user.getId());
        }

        String token = jwtUtil.generateToken(user);
        return ResponseEntity.ok(Map.of(
                "token", token,
                "user", user
        ));
    }

    @PostMapping("/login")
    public ResponseEntity<Map<String, Object>> login(@RequestBody LoginRequest req) {
        User user = userRepository.findByEmailIgnoreCase(req.email())
                .orElseThrow(() -> new IllegalArgumentException("Invalid email or password"));
        if (!passwordEncoder.matches(req.password(), user.getPasswordHash())) {
            throw new IllegalArgumentException("Invalid email or password");
        }
        if (!user.isActive()) {
            throw new IllegalStateException("Account is disabled");
        }

        String token = jwtUtil.generateToken(user);
        Map<String, Object> body = new HashMap<>();
        body.put("token", token);
        body.put("user", user);

        if (user.getRole() == Role.OWNER) {
            subscriptionService.getOwnerSubscription(user.getId())
                    .map(OwnerSubscription::getStatus)
                    .ifPresent(status -> body.put("subscriptionStatus", status));
        } else if (user.getRole() == Role.DRIVER) {
            tripRepository.findFirstByDriverIdAndStatusOrderByStartedAtDesc(user.getId(), "LIVE")
                    .map(Trip::getId)
                    .ifPresent(tripId -> body.put("activeTripId", tripId));
        }
        return ResponseEntity.ok(body);
    }
}

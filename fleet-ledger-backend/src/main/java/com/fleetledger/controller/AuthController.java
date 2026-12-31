package com.fleetledger.controller;

import com.fleetledger.model.OwnerSubscription;
import com.fleetledger.model.Role;
import com.fleetledger.model.Trip;
import com.fleetledger.model.User;
import com.fleetledger.repository.TripRepository;
import com.fleetledger.repository.UserRepository;
import com.fleetledger.security.JwtUtil;
import com.fleetledger.service.RegistrationOtpService;
import com.fleetledger.service.SubscriptionAndCouponService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

@RestController
@RequestMapping("/api/auth")
public class AuthController {

    private static final Logger log = LoggerFactory.getLogger(AuthController.class);
    private static final int MIN_PASSWORD_LENGTH = 8;

    private final UserRepository userRepository;
    private final TripRepository tripRepository;
    private final PasswordEncoder passwordEncoder;
    private final JwtUtil jwtUtil;
    private final SubscriptionAndCouponService subscriptionService;
    private final RegistrationOtpService registrationOtpService;

    public AuthController(
            UserRepository userRepository,
            TripRepository tripRepository,
            PasswordEncoder passwordEncoder,
            JwtUtil jwtUtil,
            SubscriptionAndCouponService subscriptionService,
            RegistrationOtpService registrationOtpService
    ) {
        this.userRepository = userRepository;
        this.tripRepository = tripRepository;
        this.passwordEncoder = passwordEncoder;
        this.jwtUtil = jwtUtil;
        this.subscriptionService = subscriptionService;
        this.registrationOtpService = registrationOtpService;
    }

    public record RegisterRequest(String name, String email, String phone, String password, Role role, Long ownerId) {}
    public record VerifyRegistrationRequest(String email, String code) {}
    public record LoginRequest(String email, String password) {}

    public record UserSummary(
            Long id,
            String name,
            String email,
            String phone,
            Role role,
            Long ownerId,
            String photoUrl,
            boolean active
    ) {
        static UserSummary from(User u) {
            return new UserSummary(
                    u.getId(),
                    u.getName(),
                    u.getEmail(),
                    u.getPhone(),
                    u.getRole(),
                    u.getOwnerId(),
                    u.getPhotoUrl(),
                    u.isActive()
            );
        }
    }

    @PostMapping("/register")
    public ResponseEntity<?> register(@RequestBody RegisterRequest req) {
        if (req == null || isBlank(req.name()) || isBlank(req.email()) || isBlank(req.password())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "name, email, and password are required");
        }
        if (req.password().length() < MIN_PASSWORD_LENGTH) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "password must be at least " + MIN_PASSWORD_LENGTH + " characters"
            );
        }
        if (req.role() == Role.SUPER_OWNER) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "SUPER_OWNER cannot be registered publicly");
        }

        String normalizedEmail = normalizeEmail(req.email());
        if (userRepository.existsByEmailIgnoreCase(normalizedEmail)) {
            return ResponseEntity.status(HttpStatus.CONFLICT)
                    .cacheControl(CacheControl.noStore())
                    .body(Map.of("error", "Email already registered"));
        }

        Role assignedRole = req.role() != null ? req.role() : Role.OWNER;
        Long ownerIdLong = null;
        if (assignedRole == Role.DRIVER) {
            if (req.ownerId() == null || req.ownerId() <= 0) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "DRIVER registration requires a valid ownerId");
            }
            User owner = userRepository.findById(req.ownerId())
                    .orElseThrow(() -> new ResponseStatusException(HttpStatus.BAD_REQUEST, "Referenced owner does not exist"));
            if (owner.getRole() != Role.OWNER || !owner.isActive()) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Referenced owner is invalid or inactive");
            }
            ownerIdLong = owner.getId();
        }

        String ownerIdStr = ownerIdLong != null ? String.valueOf(ownerIdLong) : null;
        String channelUsed = registrationOtpService.startRegistrationOtp(
                req.name().trim(),
                normalizedEmail,
                req.phone() != null ? req.phone().trim() : null,
                req.password(),
                assignedRole.name(),
                ownerIdStr
        );

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("otpRequired", true);
        body.put("channel", channelUsed);
        body.put("email", normalizedEmail);
        body.put("message", "OTP sent for registration verification");
        return ResponseEntity.status(HttpStatus.ACCEPTED)
                .cacheControl(CacheControl.noStore())
                .body(body);
    }

    @PostMapping("/register/verify")
    @Transactional
    public ResponseEntity<?> verifyRegister(@RequestBody VerifyRegistrationRequest req) {
        if (req == null || isBlank(req.email()) || isBlank(req.code())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "email and code are required");
        }

        String normalizedEmail = normalizeEmail(req.email());
        RegistrationOtpService.PendingRegistration pending =
                registrationOtpService.consumeVerifiedRegistration(normalizedEmail, req.code().trim());
        if (pending == null || isBlank(pending.email()) || isBlank(pending.role())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid or expired registration state");
        }

        String pendingEmail = normalizeEmail(pending.email());
        if (userRepository.existsByEmailIgnoreCase(pendingEmail)) {
            return ResponseEntity.status(HttpStatus.CONFLICT)
                    .cacheControl(CacheControl.noStore())
                    .body(Map.of("error", "Email already registered"));
        }

        Role assignedRole;
        try {
            assignedRole = Role.valueOf(pending.role().trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ex) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid role in pending registration");
        }
        if (assignedRole == Role.SUPER_OWNER) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "SUPER_OWNER cannot be registered publicly");
        }

        Long ownerIdLong = null;
        if (assignedRole == Role.DRIVER) {
            if (isBlank(pending.ownerId())) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "DRIVER registration requires ownerId");
            }
            try {
                ownerIdLong = Long.parseLong(pending.ownerId().trim());
            } catch (NumberFormatException ex) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid ownerId in pending registration");
            }
            if (ownerIdLong <= 0) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "DRIVER registration requires a valid ownerId");
            }
            User owner = userRepository.findById(ownerIdLong)
                    .orElseThrow(() -> new ResponseStatusException(HttpStatus.BAD_REQUEST, "Referenced owner does not exist"));
            if (owner.getRole() != Role.OWNER || !owner.isActive()) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Referenced owner is invalid or inactive");
            }
            long currentDrivers = userRepository.countByOwnerIdAndRole(ownerIdLong, Role.DRIVER);
            enforceDriverQuotaIfPresent(ownerIdLong, currentDrivers);
        }

        String safeName = pending.name() != null && !pending.name().isBlank()
                ? pending.name().trim()
                : pendingEmail;

        User savedUser;
        try {
            savedUser = userRepository.save(User.builder()
                    .name(safeName)
                    .email(pendingEmail)
                    .phone(pending.phone() != null ? pending.phone().trim() : null)
                    .passwordHash(pending.passwordHash())
                    .role(assignedRole)
                    .ownerId(ownerIdLong)
                    .active(true)
                    .build());
        } catch (DataIntegrityViolationException ex) {
            return ResponseEntity.status(HttpStatus.CONFLICT)
                    .cacheControl(CacheControl.noStore())
                    .body(Map.of("error", "Email already registered"));
        }

        if (assignedRole == Role.OWNER) {
            try {
                subscriptionService.startTrialForNewOwner(savedUser.getId());
            } catch (Exception ex) {
                log.warn("Could not start trial subscription for new owner {}: {}", savedUser.getId(), ex.getMessage());
            }
        }

        String token = jwtUtil.generateToken(savedUser);
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("token", token);
        body.put("user", UserSummary.from(savedUser));
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(body);
    }

    @PostMapping("/login")
    public ResponseEntity<?> login(@RequestBody LoginRequest req) {
        if (req == null || isBlank(req.email()) || req.password() == null || req.password().isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid email or password");
        }

        String normalizedEmail = normalizeEmail(req.email());
        User user = userRepository.findByEmailIgnoreCase(normalizedEmail)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Invalid email or password"));

        if (user.getPasswordHash() == null || !passwordEncoder.matches(req.password(), user.getPasswordHash())) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Invalid email or password");
        }
        if (!user.isActive()) {
            throw new AccessDeniedException("Account is disabled");
        }

        String token = jwtUtil.generateToken(user);
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("token", token);
        body.put("user", UserSummary.from(user));

        if (user.getRole() == Role.OWNER) {
            try {
                subscriptionService.getOwnerSubscription(user.getId())
                        .map(OwnerSubscription::getStatus)
                        .ifPresent(status -> body.put("subscriptionStatus", status));
            } catch (Exception ex) {
                log.warn("Could not lookup subscription for owner {} during login: {}", user.getId(), ex.getMessage());
            }
        } else if (user.getRole() == Role.DRIVER) {
            try {
                tripRepository.findFirstByDriverIdAndStatusOrderByStartedAtDesc(user.getId(), "LIVE")
                        .map(Trip::getId)
                        .ifPresent(tripId -> body.put("activeTripId", tripId));
            } catch (Exception ex) {
                log.warn("Could not lookup LIVE trip for driver {} during login: {}", user.getId(), ex.getMessage());
            }
        }
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(body);
    }

    private void enforceDriverQuotaIfPresent(Long ownerId, long currentDrivers) {
        try {
            var method = subscriptionService.getClass().getMethod("assertDriverQuota", Long.class, long.class);
            method.invoke(subscriptionService, ownerId, currentDrivers);
        } catch (NoSuchMethodException ignored) {
            // Optional quota method not yet added to SubscriptionAndCouponService
        } catch (java.lang.reflect.InvocationTargetException ex) {
            if (ex.getTargetException() instanceof RuntimeException re) {
                throw re;
            }
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Driver quota exceeded");
        } catch (Exception ex) {
            log.warn("Driver quota check failed for owner {}: {}", ownerId, ex.getMessage());
        }
    }

    private static String normalizeEmail(String email) {
        return email.trim().toLowerCase(Locale.ROOT);
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }
}
package com.fleetledger.config;

import com.fleetledger.model.Role;
import com.fleetledger.model.SubscriptionPlan;
import com.fleetledger.model.User;
import com.fleetledger.repository.SubscriptionPlanRepository;
import com.fleetledger.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.CommandLineRunner;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.Locale;
import java.util.Set;

@Slf4j
@Component
@RequiredArgsConstructor
public class DataInitializer implements CommandLineRunner {

    private static final int MIN_SEED_PASSWORD_LENGTH = 12;
    private static final Set<String> FORBIDDEN_SEED_PASSWORDS = Set.of(
            "admin@12345",
            "password",
            "password123",
            "changeme",
            "superowner@123"
    );

    private final UserRepository userRepository;
    private final SubscriptionPlanRepository planRepository;
    private final PasswordEncoder passwordEncoder;

    @Value("${app.seed.enabled:false}")
    private boolean seedEnabled;

    @Value("${app.seed.super-owner.email:}")
    private String superOwnerEmail;

    @Value("${app.seed.super-owner.password:}")
    private String superOwnerPassword;

    @Override
    @Transactional
    public void run(String... args) {
        if (!seedEnabled) {
            log.debug("DataInitializer skipped because app.seed.enabled=false");
            return;
        }

        seedSuperOwner();

        seedPlan("TRIAL", "14-Day Free Trial", "Up to 3 trucks, full access for 14 days", 3, "0", "0", 14, true, false, 0);
        seedPlan("STARTER", "Starter Fleet", "Ideal for small transporters up to 5 trucks", 5, "999", "9990", 0, true, true, 1);
        seedPlan("GROWTH", "Growth Fleet", "For growing fleets up to 15 trucks", 15, "2499", "24990", 0, true, true, 2);
        seedPlan("PRO", "Pro Fleet", "For large fleets up to 40 trucks", 40, "5999", "59990", 0, true, true, 3);
    }

    private void seedSuperOwner() {
        if (superOwnerEmail == null || superOwnerEmail.isBlank()
                || superOwnerPassword == null || superOwnerPassword.isBlank()) {
            log.warn("Skipping SUPER_OWNER seeding: email or password not configured");
            return;
        }

        String trimmedPassword = superOwnerPassword.trim();
        if (trimmedPassword.length() < MIN_SEED_PASSWORD_LENGTH
                || FORBIDDEN_SEED_PASSWORDS.contains(trimmedPassword.toLowerCase(Locale.ROOT))) {
            throw new IllegalStateException(
                    "Refusing to seed SUPER_OWNER with weak or default password; set a strong APP_SEED_SUPER_OWNER_PASSWORD"
            );
        }

        String normalizedEmail = superOwnerEmail.trim().toLowerCase(Locale.ROOT);
        if (userRepository.existsByEmailIgnoreCase(normalizedEmail)) {
            return;
        }

        try {
            userRepository.save(User.builder()
                    .name("Platform Super Owner")
                    .email(normalizedEmail)
                    .passwordHash(passwordEncoder.encode(trimmedPassword))
                    .role(Role.SUPER_OWNER)
                    .active(true)
                    .build());
            log.info("Seeded SUPER_OWNER account for {}", normalizedEmail);
        } catch (DataIntegrityViolationException ex) {
            log.debug("SUPER_OWNER already exists concurrently for {}", normalizedEmail);
        }
    }

    private void seedPlan(String code, String name, String desc, int maxVehicles,
                          String monthly, String annual, int trialDays,
                          boolean active, boolean publicPlan, int sortOrder) {
        String normalizedCode = code.trim().toUpperCase(Locale.ROOT);
        if (planRepository.findByPlanCodeIgnoreCase(normalizedCode).isPresent()) {
            return;
        }

        try {
            planRepository.save(SubscriptionPlan.builder()
                    .planCode(normalizedCode)
                    .displayName(name)
                    .description(desc)
                    .maxVehicles(maxVehicles)
                    .monthlyPriceInr(new BigDecimal(monthly))
                    .annualPriceInr(new BigDecimal(annual))
                    .trialDays(trialDays)
                    .active(active)
                    .publicPlan(publicPlan)
                    .sortOrder(sortOrder)
                    .build());
        } catch (DataIntegrityViolationException ex) {
            log.debug("Subscription plan {} already exists concurrently", normalizedCode);
        }
    }
}
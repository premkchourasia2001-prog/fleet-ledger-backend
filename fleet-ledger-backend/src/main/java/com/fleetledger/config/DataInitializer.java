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
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;

@Slf4j
@Component
@RequiredArgsConstructor
public class DataInitializer implements CommandLineRunner {

    private final UserRepository userRepository;
    private final SubscriptionPlanRepository planRepository;
    private final PasswordEncoder passwordEncoder;

    @Value("${app.seed.super-owner.email}")
    private String superOwnerEmail;

    @Value("${app.seed.super-owner.password}")
    private String superOwnerPassword;

    @Override
    public void run(String... args) {
        if (!userRepository.existsByEmailIgnoreCase(superOwnerEmail)) {
            userRepository.save(User.builder()
                    .name("Platform Super Owner")
                    .email(superOwnerEmail)
                    .passwordHash(passwordEncoder.encode(superOwnerPassword))
                    .role(Role.SUPER_OWNER)
                    .active(true)
                    .build());
            log.info("Seeded default SUPER_OWNER: {}", superOwnerEmail);
        }

        seedPlan("TRIAL", "14-Day Free Trial", "Up to 3 trucks, full access for 14 days", 3, "0", "0", 14, true, false, 0);
        seedPlan("STARTER", "Starter Fleet", "Ideal for small transporters up to 5 trucks", 5, "999", "9990", 0, true, true, 1);
        seedPlan("GROWTH", "Growth Fleet", "For growing fleets up to 15 trucks", 15, "2499", "24990", 0, true, true, 2);
        seedPlan("PRO", "Pro Fleet", "For large fleets up to 40 trucks", 40, "5999", "59990", 0, true, true, 3);
    }

    private void seedPlan(String code, String name, String desc, int maxVehicles,
                          String monthly, String annual, int trialDays,
                          boolean active, boolean publicPlan, int sortOrder) {
        if (planRepository.findByPlanCodeIgnoreCase(code).isEmpty()) {
            planRepository.save(SubscriptionPlan.builder()
                    .planCode(code)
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
        }
    }
}

package com.fleetledger.repository;

import com.fleetledger.model.AntiTheftSettings;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface AntiTheftSettingsRepository extends JpaRepository<AntiTheftSettings, Long> {
    Optional<AntiTheftSettings> findByOwnerId(Long ownerId);
}

package com.fleetledger.repository;

import com.fleetledger.model.OwnerSubscription;
import com.fleetledger.model.SubscriptionStatus;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface OwnerSubscriptionRepository extends JpaRepository<OwnerSubscription, Long> {
    Optional<OwnerSubscription> findByOwnerId(Long ownerId);
    long countByStatus(SubscriptionStatus status);
}

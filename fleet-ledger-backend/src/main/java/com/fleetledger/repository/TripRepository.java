package com.fleetledger.repository;

import com.fleetledger.model.Trip;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface TripRepository extends JpaRepository<Trip, Long> {
    List<Trip> findAllByOwnerIdOrderByStartedAtDesc(Long ownerId);
    List<Trip> findAllByOwnerIdAndStatus(Long ownerId, String status);
    Optional<Trip> findFirstByDriverIdAndStatusOrderByStartedAtDesc(Long driverId, String status);
    long countByStatus(String status);
}

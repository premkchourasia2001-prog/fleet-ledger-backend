package com.fleetledger.repository;

import com.fleetledger.model.Trip;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface TripRepository extends JpaRepository<Trip, Long> {
    List<Trip> findAllByOwnerIdOrderByStartedAtDesc(Long ownerId);
    List<Trip> findAllByOwnerIdAndStatus(Long ownerId, String status);
    Optional<Trip> findFirstByDriverIdAndStatusOrderByStartedAtDesc(Long driverId, String status);
    long countByStatus(String status);

    boolean existsByOwnerId(Long ownerId);
    boolean existsByOwnerIdAndStatusIn(Long ownerId, Collection<String> statuses);
    boolean existsByVehicleIdAndStatusIn(Long vehicleId, Collection<String> statuses);
    boolean existsByDriverIdAndStatusIn(Long driverId, Collection<String> statuses);

    void deleteAllByOwnerId(Long ownerId);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("UPDATE Trip t SET t.vehicleId = null WHERE t.vehicleId = :vehicleId")
    void detachVehicleFromTrips(@Param("vehicleId") Long vehicleId);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("UPDATE Trip t SET t.driverId = null WHERE t.driverId = :driverId")
    void detachDriverFromTrips(@Param("driverId") Long driverId);
}
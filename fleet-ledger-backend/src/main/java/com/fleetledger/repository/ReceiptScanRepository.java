package com.fleetledger.repository;

import com.fleetledger.model.ReceiptScan;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface ReceiptScanRepository extends JpaRepository<ReceiptScan, String> {

    Optional<ReceiptScan> findByScanId(String scanId);

    Optional<ReceiptScan> findByScanIdAndDriverId(String scanId, Long driverId);

    List<ReceiptScan> findAllByTripId(Long tripId);

    boolean existsByOwnerIdAndReceiptSha256AndStatusNot(Long ownerId, String receiptSha256, String status);

    void deleteAllByScanIdIn(Collection<String> scanIds);
}
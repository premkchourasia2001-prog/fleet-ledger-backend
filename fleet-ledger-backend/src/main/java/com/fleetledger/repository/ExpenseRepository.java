package com.fleetledger.repository;

import com.fleetledger.model.Expense;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface ExpenseRepository extends JpaRepository<Expense, Long> {

    List<Expense> findAllByTripId(Long tripId);

    List<Expense> findAllByTripIdOrderByCreatedAtDesc(Long tripId);

    List<Expense> findAllByOwnerIdOrderByCreatedAtDesc(Long ownerId);

    List<Expense> findAllByOwnerIdAndVerificationStatusOrderByCreatedAtDesc(
            Long ownerId,
            String verificationStatus
    );

    long countByOwnerIdAndFlaggedForReviewTrue(Long ownerId);

    long countByOwnerIdAndVerificationStatus(Long ownerId, String verificationStatus);

    boolean existsByOwnerIdAndReceiptSha256(Long ownerId, String receiptSha256);

    boolean existsByOwnerIdAndTransactionIdIgnoreCase(Long ownerId, String transactionId);

    Optional<Expense> findByScanId(String scanId);

    List<Expense> findAllByScanId(String scanId);

    void deleteAllByTripId(Long tripId);

    void deleteAllByOwnerId(Long ownerId);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("UPDATE Expense e SET e.receiptImageUrl = NULL WHERE e.tripId = :tripId AND e.receiptImageUrl IS NOT NULL")
    int clearReceiptImageUrlsByTripId(@Param("tripId") Long tripId);
}
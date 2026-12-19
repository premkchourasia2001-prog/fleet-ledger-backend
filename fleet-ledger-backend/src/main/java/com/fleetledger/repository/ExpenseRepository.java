package com.fleetledger.repository;

import com.fleetledger.model.Expense;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface ExpenseRepository extends JpaRepository<Expense, Long> {
    List<Expense> findAllByTripIdOrderByCreatedAtDesc(Long tripId);
    List<Expense> findAllByOwnerIdOrderByCreatedAtDesc(Long ownerId);
    long countByOwnerIdAndFlaggedForReviewTrue(Long ownerId);
}

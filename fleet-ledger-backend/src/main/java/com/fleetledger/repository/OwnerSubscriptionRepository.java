package com.fleetledger.repository;

import com.fleetledger.model.OwnerSubscription;
import com.fleetledger.model.SubscriptionStatus;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface OwnerSubscriptionRepository extends JpaRepository<OwnerSubscription, Long> {

    Optional<OwnerSubscription> findByOwnerId(Long ownerId);

    Optional<OwnerSubscription> findByIdAndOwnerId(Long id, Long ownerId);

    List<OwnerSubscription> findAllByOwnerIdOrderByCreatedAtDesc(Long ownerId);

    long countByStatus(SubscriptionStatus status);

    List<OwnerSubscription> findAllByStatusInAndEndsAtLessThanEqual(
            Collection<SubscriptionStatus> statuses,
            Instant cutoff
    );

    List<OwnerSubscription> findAllByStatusIn(Collection<SubscriptionStatus> statuses);

    List<OwnerSubscription> findAllByOwnerIdAndStatusIn(
            Long ownerId,
            Collection<SubscriptionStatus> statuses
    );

    List<OwnerSubscription> findAllByOwnerIdAndStatusInOrderByStartsAtAscIdAsc(
            Long ownerId,
            Collection<SubscriptionStatus> statuses
    );

    Optional<OwnerSubscription> findFirstByOwnerIdAndStatusInOrderByEndsAtDesc(
            Long ownerId,
            Collection<SubscriptionStatus> statuses
    );

    Optional<OwnerSubscription> findByRazorpayOrderId(String razorpayOrderId);

    Optional<OwnerSubscription> findByRazorpayPaymentId(String razorpayPaymentId);

    Optional<OwnerSubscription> findByRefundId(String refundId);
}
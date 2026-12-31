package com.fleetledger.repository;

import com.fleetledger.model.PaymentTransaction;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface PaymentTransactionRepository extends JpaRepository<PaymentTransaction, Long> {
    Optional<PaymentTransaction> findByGatewayOrderId(String gatewayOrderId);

    Optional<PaymentTransaction> findByGatewayPaymentId(String gatewayPaymentId);

    Optional<PaymentTransaction> findFirstByGatewayPaymentIdOrderByCreatedAtDesc(String gatewayPaymentId);

    List<PaymentTransaction> findAllByOwnerIdOrderByCreatedAtDesc(Long ownerId);
}
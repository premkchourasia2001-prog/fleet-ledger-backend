package com.fleetledger.repository;

import com.fleetledger.model.Role;
import com.fleetledger.model.User;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface UserRepository extends JpaRepository<User, Long> {
    Optional<User> findByEmailIgnoreCase(String email);
    boolean existsByEmailIgnoreCase(String email);
    List<User> findAllByRole(Role role);
    List<User> findAllByOwnerIdAndRole(Long ownerId, Role role);
    long countByRole(Role role);
}

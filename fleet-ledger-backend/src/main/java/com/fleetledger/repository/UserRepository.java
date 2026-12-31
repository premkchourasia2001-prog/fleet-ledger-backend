package com.fleetledger.repository;

import com.fleetledger.model.Role;
import com.fleetledger.model.User;
import jakarta.persistence.LockModeType;
import jakarta.persistence.QueryHint;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.jpa.repository.QueryHints;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface UserRepository extends JpaRepository<User, Long> {

    Optional<User> findByEmailIgnoreCase(String email);

    boolean existsByEmailIgnoreCase(String email);

    List<User> findAllByRole(Role role);

    List<User> findAllByOwnerIdAndRole(Long ownerId, Role role);

    List<User> findAllByOwnerIdAndRoleOrderByIdDesc(Long ownerId, Role role);

    long countByRole(Role role);

    long countByOwnerIdAndRole(Long ownerId, Role role);

    boolean existsByOwnerIdAndRole(Long ownerId, Role role);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("DELETE FROM User u WHERE u.ownerId = :ownerId AND u.role = :role")
    int deleteAllByOwnerIdAndRole(@Param("ownerId") Long ownerId, @Param("role") Role role);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @QueryHints(@QueryHint(name = "jakarta.persistence.lock.timeout", value = "5000"))
    @Query("SELECT u FROM User u WHERE u.id = :id")
    Optional<User> findByIdForUpdate(@Param("id") Long id);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @QueryHints(@QueryHint(name = "jakarta.persistence.lock.timeout", value = "5000"))
    @Query("SELECT u FROM User u WHERE u.id = :id AND u.ownerId = :ownerId")
    Optional<User> findByIdAndOwnerIdForUpdate(@Param("id") Long id, @Param("ownerId") Long ownerId);
}
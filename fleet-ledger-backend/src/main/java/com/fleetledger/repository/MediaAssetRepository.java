package com.fleetledger.repository;

import com.fleetledger.model.MediaAsset;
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
import java.util.UUID;

public interface MediaAssetRepository extends JpaRepository<MediaAsset, Long> {

    Optional<MediaAsset> findByFolderAndFilename(String folder, String filename);

    Optional<MediaAsset> findByPublicId(UUID publicId);

    boolean existsByFolderAndFilename(String folder, String filename);

    List<MediaAsset> findAllByOwnerId(Long ownerId);

    List<MediaAsset> findAllByOwnerIdOrderByIdDesc(Long ownerId);

    List<MediaAsset> findAllByDriverId(Long driverId);

    List<MediaAsset> findAllByDriverIdOrderByIdDesc(Long driverId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @QueryHints(@QueryHint(name = "jakarta.persistence.lock.timeout", value = "5000"))
    @Query("SELECT m FROM MediaAsset m WHERE m.folder = :folder AND m.filename = :filename")
    Optional<MediaAsset> findByFolderAndFilenameForUpdate(
            @Param("folder") String folder,
            @Param("filename") String filename
    );

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("DELETE FROM MediaAsset m WHERE m.ownerId = :ownerId")
    int deleteAllByOwnerId(@Param("ownerId") Long ownerId);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("DELETE FROM MediaAsset m WHERE m.driverId = :driverId")
    int deleteAllByDriverId(@Param("driverId") Long driverId);
}
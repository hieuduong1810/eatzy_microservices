package com.eatzy.auth.repository;

import com.eatzy.auth.domain.DriverKycRevision;

import jakarta.persistence.LockModeType;

import org.springframework.data.domain.*;
import org.springframework.data.jpa.repository.*;

import java.util.Optional;

public interface DriverKycRevisionRepository extends JpaRepository<DriverKycRevision, Long> {
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select r from DriverKycRevision r where r.id=:id")
    Optional<DriverKycRevision> findLocked(Long id);

    Page<DriverKycRevision> findByDriverProfileId(Long profileId, Pageable pageable);

    Page<DriverKycRevision> findByStatus(String status, Pageable pageable);
}

package com.eatzy.auth.repository;

import com.eatzy.auth.domain.DriverProfile;

import java.util.Optional;

public interface DriverProfileLocks {
    Optional<DriverProfile> findLockedByUserId(Long userId);

    Optional<DriverProfile> findLockedById(Long id);
}

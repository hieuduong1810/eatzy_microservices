package com.eatzy.auth.repository;

import com.eatzy.auth.domain.PasswordReset;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

import java.util.Optional;

public interface PasswordResetRepository extends JpaRepository<PasswordReset, Long> {
    Optional<PasswordReset> findByUserId(Long userId);

    @Modifying(flushAutomatically = true)
    @Query("delete from PasswordReset r where r.user.id=:userId")
    int deleteByUserId(Long userId);
}

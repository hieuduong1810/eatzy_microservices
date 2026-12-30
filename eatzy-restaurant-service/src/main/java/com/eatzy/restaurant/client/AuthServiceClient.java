package com.eatzy.restaurant.client;

import com.eatzy.common.dto.StaffAccount;

import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/** The accounts of the people who work for a store. */
@FeignClient(name = "eatzy-auth-service")
public interface AuthServiceClient {
    /** Makes an account that cannot sign in before it is unlocked. */
    @PostMapping("/api/v1/internal/auth/staff")
    StaffAccount create(@RequestBody StaffAccount.Create account);

    @PostMapping("/api/v1/internal/auth/staff/display")
    List<StaffAccount> display(@RequestBody List<Long> ids);

    /** A lock also ends the session. */
    @PutMapping("/api/v1/internal/auth/staff/{id}/active")
    void setActive(@PathVariable("id") Long id, @RequestParam("isActive") boolean isActive);

    /** Only for an account that was never used. */
    @DeleteMapping("/api/v1/internal/auth/staff/{id}")
    void discard(@PathVariable("id") Long id);
}

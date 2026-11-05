package com.eatzy.communication.designpattern.adapter;

import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;

import java.util.Map;

/**
 * Adapter Pattern - Feign Client for interacting with Auth Service.
 */
@FeignClient(name = "eatzy-auth-service")
public interface AuthServiceClient {
    @GetMapping("/api/v1/internal/auth/sessions/{id}")
    Map<String,Object> getSessionStatus(@PathVariable("id") Long id);
    @GetMapping("/api/v1/driver-profiles/internal/user/{userId}")
    Map<String,Object> getDriverProfileByUserId(@PathVariable("userId") Long userId);
    @GetMapping("/api/v1/users/internal/{userId}")
    Map<String, Object> getUserById(@PathVariable("userId") Long userId);

    @GetMapping("/api/v1/users/internal/email/{email}")
    Map<String, Object> getUserByEmail(@PathVariable("email") String email);
}

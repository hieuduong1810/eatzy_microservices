package com.eatzy.auth.controller;

import com.eatzy.auth.repository.UserRepository;

import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.util.*;

@RestController
@RequestMapping("/api/v1/internal/auth/sessions")
public class SessionStatusController {
    private final UserRepository users;

    public SessionStatusController(UserRepository users) {
        this.users = users;
    }

    @GetMapping("/{id}")
    @PreAuthorize("hasRole('INTERNAL_COMMUNICATION')")
    @Transactional(readOnly = true)
    public Map<String, Object> status(@PathVariable Long id) {
        var user =
                users.findById(id)
                        .orElseThrow(
                                () ->
                                        new org.springframework.web.server.ResponseStatusException(
                                                org.springframework.http.HttpStatus.NOT_FOUND));
        var result = new LinkedHashMap<String, Object>();
        result.put("id", user.getId());
        result.put("isActive", Boolean.TRUE.equals(user.getIsActive()) && !user.isAccountBlocked());
        result.put("sessionId", user.getSessionId());
        if (user.getRole() != null)
            result.put(
                    "role",
                    Map.of("name", user.getRole().getName(), "active", user.getRole().isActive()));
        return result;
    }
}

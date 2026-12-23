package com.eatzy.auth.controller;

import com.eatzy.auth.repository.UserRepository;
import com.eatzy.common.dto.UserDisplay;

import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.*;

@RestController
@RequestMapping("/api/v1/internal/users/display")
public class UserDisplayController {
    private final UserRepository users;

    public UserDisplayController(UserRepository users) {
        this.users = users;
    }

    @PostMapping
    @PreAuthorize("hasAnyRole('INTERNAL_INTERACTION', 'INTERNAL_PAYMENT')")
    public List<UserDisplay> display(@RequestBody List<Long> ids) {
        if (ids == null || ids.size() > 100 || ids.stream().anyMatch(id -> id == null || id <= 0))
            throw new IllegalArgumentException("Provide at most 100 valid user IDs");
        return ids.isEmpty() ? List.of() : users.findDisplayByIds(new HashSet<>(ids));
    }
}

package com.eatzy.auth.controller;

import com.eatzy.auth.domain.User;
import com.eatzy.auth.repository.UserRepository;
import com.eatzy.auth.service.AccountMaker;
import com.eatzy.auth.service.UserService;
import com.eatzy.auth.util.SecurityUtil;
import com.eatzy.common.dto.StaffAccount;
import com.eatzy.common.exception.IdInvalidException;

import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.util.HashSet;
import java.util.List;

/** The accounts of store staff. The restaurant service knows who works where and who may change it. */
@RestController
@RequestMapping("/api/v1/internal/auth/staff")
@PreAuthorize("hasRole('INTERNAL_RESTAURANT')")
public class StaffAccountController {
    private final AccountMaker accounts;
    private final UserRepository users;
    private final UserService userService;

    public StaffAccountController(AccountMaker accounts, UserRepository users, UserService userService) {
        this.accounts = accounts;
        this.users = users;
        this.userService = userService;
    }

    @PostMapping
    public StaffAccount create(@RequestBody StaffAccount.Create request) throws IdInvalidException {
        User user =
                accounts.create(
                        "RESTAURANT",
                        request.name(),
                        request.email(),
                        request.phoneNumber(),
                        request.password(),
                        false);
        return new StaffAccount(user.getId(), user.getName(), user.getEmail(), user.getPhoneNumber());
    }

    @PostMapping("/display")
    public List<StaffAccount> display(@RequestBody List<Long> ids) {
        if (ids == null || ids.size() > 100 || ids.stream().anyMatch(id -> id == null || id <= 0))
            throw new IllegalArgumentException("Provide at most 100 valid user IDs");
        if (ids.isEmpty()) return List.of();
        return users.orderDisplay(List.copyOf(new HashSet<>(ids))).stream()
                .map(user -> new StaffAccount(user.getId(), user.getName(), user.getEmail(), user.getPhoneNumber()))
                .toList();
    }

    @PutMapping("/{id}/active")
    public void setActive(@PathVariable("id") Long id, @RequestParam("isActive") boolean isActive)
            throws IdInvalidException {
        storeAccount(id);
        userService.setUserActiveStatus(id, isActive);
    }

    /** Takes back an account that was never unlocked. */
    @DeleteMapping("/{id}")
    @Transactional(rollbackFor = Exception.class)
    public void discard(@PathVariable("id") Long id) throws IdInvalidException {
        User user = storeAccount(id);
        if (!user.isAccountBlocked() || user.getSessionId() != null || user.getRefreshToken() != null)
            throw new IdInvalidException("This account is in use");
        userService.handleDeleteUser(id);
    }

    private User storeAccount(Long id) throws IdInvalidException {
        return users.findById(id)
                .filter(user -> SecurityUtil.authorities(user.getRole()).contains("ROLE_RESTAURANT"))
                .orElseThrow(() -> new IdInvalidException("This account does not exist"));
    }
}

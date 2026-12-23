package com.eatzy.auth.service;

import com.eatzy.auth.repository.UserRepository;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.UUID;

@Service
public class AccountSessionService {
    private final UserRepository users;

    public AccountSessionService(UserRepository users) {
        this.users = users;
    }

    @Transactional
    public String open(String email, String refreshToken) {
        if (refreshToken == null || refreshToken.isBlank())
            throw new IllegalArgumentException("Refresh token required");
        String session = UUID.randomUUID().toString();
        return users.openSession(email, refreshToken, session, Instant.now()) == 1 ? session : null;
    }

    @Transactional
    public void revoke(String email, String session) {
        if (session != null) users.revokeSession(email, session, Instant.now());
    }
}

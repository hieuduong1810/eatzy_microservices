package com.eatzy.auth.service;

import com.eatzy.auth.domain.User;
import com.eatzy.common.exception.IdInvalidException;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class RegistrationService {
    private final UserService users;
    private final EmailVerificationService verification;

    public RegistrationService(UserService users, EmailVerificationService verification) {
        this.users = users;
        this.verification = verification;
    }
    /**
     * User, hashed challenge and encrypted delivery job commit together. SMTP runs after commit.
     */
    @Transactional(rollbackFor = Exception.class)
    public User register(User input) throws IdInvalidException {
        User saved = users.handleCreateUser(input);
        verification.sendVerificationEmail(saved);
        return saved;
    }

    /** The same for somebody who applies as a driver: the documents follow after signing in. */
    @Transactional(rollbackFor = Exception.class)
    public User registerDriver(User input) throws IdInvalidException {
        User saved = users.handleCreateDriver(input);
        verification.sendVerificationEmail(saved);
        return saved;
    }

    /** The same for the owner of a store, which they describe after signing in. */
    @Transactional(rollbackFor = Exception.class)
    public User registerRestaurantOwner(User input) throws IdInvalidException {
        User saved = users.handleCreateRestaurantOwner(input);
        verification.sendVerificationEmail(saved);
        return saved;
    }
}

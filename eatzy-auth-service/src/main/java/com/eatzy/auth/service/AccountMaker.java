package com.eatzy.auth.service;

import com.eatzy.auth.domain.Role;
import com.eatzy.auth.domain.User;
import com.eatzy.auth.repository.UserRepository;
import com.eatzy.common.exception.IdInvalidException;

import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Accounts that somebody else makes: a store owner for the staff, a main administrator for the others. That person
 * vouches for the address, so no code is mailed.
 */
@Service
public class AccountMaker {
    private static final int MAX_TEXT = 255;

    private final UserRepository users;
    private final RoleService roles;
    private final PasswordEncoder encoder;

    public AccountMaker(UserRepository users, RoleService roles, PasswordEncoder encoder) {
        this.users = users;
        this.roles = roles;
        this.encoder = encoder;
    }

    /** `isActive` false: it cannot sign in before it is unlocked. */
    @Transactional(rollbackFor = Exception.class)
    public User create(
            String roleName, String name, String email, String phoneNumber, String password, boolean isActive)
            throws IdInvalidException {
        String address = text(email);
        if (address == null || !address.matches("[^\\s@]+@[^\\s@]+\\.[^\\s@]+"))
            throw new IdInvalidException("Enter a valid email address");
        String fullName = text(name);
        if (fullName == null) throw new IdInvalidException("Enter a name");
        PasswordService.requireUsable(password);
        if (users.existsByEmail(address))
            throw new IdInvalidException("Email already exists: " + address);
        Role role = roles.getRoleByName(roleName);
        if (role == null || !role.isActive())
            throw new IllegalStateException("The role " + roleName + " is not available");
        return users.saveAndFlush(
                User.builder()
                        .name(fullName)
                        .email(address)
                        .phoneNumber(text(phoneNumber))
                        .password(encoder.encode(password))
                        .isActive(isActive)
                        .accountBlocked(!isActive)
                        .role(role)
                        .build());
    }

    private static String text(String value) throws IdInvalidException {
        if (value == null || value.isBlank()) return null;
        if (value.strip().length() > MAX_TEXT) throw new IdInvalidException("This text is too long");
        return value.strip();
    }
}

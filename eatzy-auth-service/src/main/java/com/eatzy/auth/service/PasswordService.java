package com.eatzy.auth.service;

import com.eatzy.auth.domain.PasswordReset;
import com.eatzy.auth.domain.User;
import com.eatzy.auth.repository.PasswordResetRepository;
import com.eatzy.auth.repository.UserRepository;
import com.eatzy.common.exception.IdInvalidException;

import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;

/** A forgotten password is replaced with a mailed code, a known one with itself. */
@Service
public class PasswordService {
    static final int MIN_LENGTH = 8;

    /** BCrypt looks at no more than this. */
    static final int MAX_BYTES = 72;

    static final Duration VALID_FOR = Duration.ofMinutes(15);
    static final Duration BETWEEN_CODES = Duration.ofMinutes(1);
    static final int MAX_FAILURES = 5;

    private final UserRepository users;
    private final PasswordResetRepository resets;
    private final OtpDeliveryStore deliveries;
    private final PasswordEncoder encoder;
    private final SecureRandom random = new SecureRandom();

    public PasswordService(
            UserRepository users,
            PasswordResetRepository resets,
            OtpDeliveryStore deliveries,
            PasswordEncoder encoder) {
        this.users = users;
        this.resets = resets;
        this.deliveries = deliveries;
        this.encoder = encoder;
    }

    /**
     * Mails a code, if there is an account that can sign in. The caller never learns whether there
     * is one, nor that the last code is less than a minute old.
     */
    @Transactional
    public void sendCode(String email) {
        User user = users.findLockedByEmail(email.trim()).orElse(null);
        if (user == null || !canSignIn(user)) return;
        Instant now = Instant.now();
        var previous = resets.findByUserId(user.getId());
        if (previous.isPresent()
                && previous.get().getCreatedAt().isAfter(now.minus(BETWEEN_CODES))) return;
        resets.deleteByUserId(user.getId());

        String code = String.valueOf(100000 + random.nextInt(900000));
        var reset =
                resets.saveAndFlush(
                        new PasswordReset(user, encoder.encode(code), now, now.plus(VALID_FOR)));
        deliveries.enqueue(
                reset,
                new OtpDeliveryStore.Payload(
                        user.getEmail(),
                        user.getName() == null || user.getName().isBlank()
                                ? "there"
                                : user.getName(),
                        code,
                        ""));
    }

    /** Whether the code is right, before a new password is asked for. The code stays valid. */
    @Transactional(noRollbackFor = IdInvalidException.class)
    public void checkCode(String email, String code) throws IdInvalidException {
        requireCode(email, code);
    }

    /** Sets the password and signs the account out everywhere. */
    @Transactional(noRollbackFor = IdInvalidException.class)
    public void reset(String email, String code, String newPassword) throws IdInvalidException {
        requireUsable(newPassword);
        User user = requireCode(email, code);
        user.setPassword(encoder.encode(newPassword));
        user.setRefreshToken(null);
        user.setSessionId(null);
        resets.deleteByUserId(user.getId());
    }

    /** An account has one session at a time, so the one that asks is the only one: it goes on. */
    @Transactional(rollbackFor = Exception.class)
    public void change(String email, String currentPassword, String newPassword)
            throws IdInvalidException {
        requireUsable(newPassword);
        User user =
                users.findLockedByEmail(email)
                        .orElseThrow(() -> new IdInvalidException("Account not found"));
        if (!encoder.matches(currentPassword, user.getPassword()))
            throw new IdInvalidException("Your current password is not right");
        if (newPassword.equals(currentPassword))
            throw new IdInvalidException("Choose a password that is different from the current one");
        user.setPassword(encoder.encode(newPassword));
        resets.deleteByUserId(user.getId());
    }

    private User requireCode(String email, String code) throws IdInvalidException {
        User user = users.findLockedByEmail(email.trim()).orElse(null);
        PasswordReset reset =
                user == null || !canSignIn(user)
                        ? null
                        : resets.findByUserId(user.getId()).orElse(null);
        // The same answer for an unknown account and for a wrong code
        if (reset == null) throw new IdInvalidException("That code is not right");
        if (reset.isExpired() || reset.getFailedAttempts() >= MAX_FAILURES)
            throw new IdInvalidException("This code is no longer valid. Ask for a new one");
        if (!encoder.matches(code, reset.getCodeHash())) {
            reset.setFailedAttempts(reset.getFailedAttempts() + 1);
            throw new IdInvalidException("That code is not right");
        }
        return user;
    }

    static boolean canSignIn(User user) {
        return Boolean.TRUE.equals(user.getIsActive()) && !user.isAccountBlocked();
    }

    /** The rule for every new password; the clients show the same one. */
    public static void requireUsable(String password) throws IdInvalidException {
        if (password == null || password.length() < MIN_LENGTH)
            throw new IdInvalidException(
                    "A password needs at least " + MIN_LENGTH + " characters");
        if (password.getBytes(StandardCharsets.UTF_8).length > MAX_BYTES)
            throw new IdInvalidException("This password is too long");
    }
}

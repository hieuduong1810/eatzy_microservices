package com.eatzy.auth.service;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Optional;
import java.util.Random;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import com.eatzy.auth.domain.EmailVerification;
import com.eatzy.auth.domain.User;
import com.eatzy.auth.repository.EmailVerificationRepository;
import com.eatzy.auth.repository.UserRepository;
import com.eatzy.common.exception.IdInvalidException;

import jakarta.servlet.http.HttpServletRequest;
import lombok.extern.slf4j.Slf4j;

@Service
@Slf4j
public class EmailVerificationService {

    private final EmailVerificationRepository emailVerificationRepository;
    private final UserRepository userRepository;
    private final OtpDeliveryStore deliveries;
    private final java.security.SecureRandom random = new java.security.SecureRandom();
    private final org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder otpEncoder = new org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder();

    public EmailVerificationService(
            EmailVerificationRepository emailVerificationRepository,
            UserRepository userRepository,
            OtpDeliveryStore deliveries) {
        this.emailVerificationRepository = emailVerificationRepository;
        this.userRepository = userRepository;
        this.deliveries = deliveries;
    }

    @Transactional(rollbackFor = Exception.class)
    public void sendVerificationEmail(User user) throws IdInvalidException {
        if (user == null) {
            throw new IdInvalidException("The account is missing");
        }

        user = userRepository.findLockedByEmail(user.getEmail()).orElseThrow(() -> new IdInvalidException("Invalid verification request"));
        if (user.isAccountBlocked() || emailVerificationRepository.existsByUserAndIsVerifiedTrue(user)) {
            throw new IdInvalidException("Account cannot be activated through email verification");
        }
        if (user.getIsActive() != null && user.getIsActive()) {
            throw new IdInvalidException("This account is already active");
        }

        Optional<EmailVerification> pending = emailVerificationRepository.findByUserAndIsVerifiedFalse(user);
        if (pending.isPresent()) {
            if (pending.get().getCreatedAt().isAfter(Instant.now().minusSeconds(60)))
                throw new IdInvalidException("Please wait at least one minute before requesting another code");
            emailVerificationRepository.delete(pending.get());
        }

        String otpCode = generateOtp();
        Instant expiresAt = Instant.now().plus(15, ChronoUnit.MINUTES);
        EmailVerification verification = new EmailVerification(user, otpEncoder.encode(otpCode), expiresAt);
        emailVerificationRepository.saveAndFlush(verification);
        deliveries.enqueue(verification, new OtpDeliveryStore.Payload(user.getEmail(),
                user.getName() != null ? user.getName() : "User", otpCode, getBaseUrl()));
    }

    @Transactional(rollbackFor = Exception.class)
    public void resendVerificationEmail(String email) throws IdInvalidException {
        User user = userRepository.findByEmail(email);

        if (user == null) {
            throw new IdInvalidException("There is no account with the email address " + email);
        }

        if (user.getIsActive() != null && user.getIsActive()) {
            throw new IdInvalidException("This account is already active");
        }

        Optional<EmailVerification> existingOpt = emailVerificationRepository
                .findTopByEmailAndIsVerifiedFalseOrderByCreatedAtDesc(email);

        if (existingOpt.isPresent()) {
            EmailVerification existing = existingOpt.get();

            if (existing.getCreatedAt().isAfter(Instant.now().minus(1, ChronoUnit.MINUTES))) {
                throw new IdInvalidException(
                        "Please wait a minute before you ask for another code");
            }
        }

        sendVerificationEmail(user);
    }

    @Transactional(noRollbackFor = IdInvalidException.class)
    public User verifyEmail(String email, String otpCode) throws IdInvalidException {
        if (email == null || otpCode == null || !otpCode.matches("[0-9]{6}"))
            throw new IdInvalidException("Invalid verification code");
        User user = userRepository.findLockedByEmail(email)
                .orElseThrow(() -> new IdInvalidException("Invalid verification code"));
        if (user.isAccountBlocked() || Boolean.TRUE.equals(user.getIsActive())
                || emailVerificationRepository.existsByUserAndIsVerifiedTrue(user))
            throw new IdInvalidException("Account cannot be activated through email verification");
        EmailVerification verification = emailVerificationRepository.findByUserAndIsVerifiedFalse(user)
                .orElseThrow(() -> new IdInvalidException("Invalid verification code"));
        if (verification.isExpired() || verification.getFailedAttempts() >= 5)
            throw new IdInvalidException("Verification code expired; request a new code");
        // Plain-text challenges from before this migration must be reissued.
        if (verification.getOtpCode() == null || !verification.getOtpCode().startsWith("$2")
                || !otpEncoder.matches(otpCode, verification.getOtpCode())) {
            verification.setFailedAttempts(verification.getFailedAttempts() + 1);
            emailVerificationRepository.save(verification);
            throw new IdInvalidException("Invalid verification code");
        }
        verification.setIsVerified(true);
        verification.setVerifiedAt(Instant.now());
        emailVerificationRepository.save(verification);
        user.setIsActive(true);
        return userRepository.save(user);
    }

    public boolean isEmailVerified(String email) {
        if (email == null || email.trim().isEmpty()) {
            return false;
        }

        User user = userRepository.findByEmail(email);

        if (user == null) {
            return false;
        }

        return user.getIsActive() != null && user.getIsActive();
    }

    public Optional<EmailVerification> getPendingVerification(User user) {
        return emailVerificationRepository.findByUserAndIsVerifiedFalse(user);
    }

    private String generateOtp() {
        int otp = 100000 + random.nextInt(900000);
        return String.valueOf(otp);
    }

    @org.springframework.beans.factory.annotation.Value("${eatzy.auth.public-base-url:http://localhost:8080}")
    private String publicBaseUrl;

    private String getBaseUrl() { return publicBaseUrl; }
}

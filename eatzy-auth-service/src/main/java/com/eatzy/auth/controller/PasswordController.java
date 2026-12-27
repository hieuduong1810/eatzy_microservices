package com.eatzy.auth.controller;

import com.eatzy.auth.service.AuthAdmissionService;
import com.eatzy.auth.service.AuthAdmissionService.Action;
import com.eatzy.auth.service.PasswordService;
import com.eatzy.common.annotation.ApiMessage;
import com.eatzy.common.exception.IdInvalidException;
import com.eatzy.common.util.SecurityUtils;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

/** Forgot: ask for a code, check it, set a new password. Change: signed in, with the old one. */
@RestController
@RequestMapping("/api/v1/auth/password")
public class PasswordController {
    private final PasswordService passwords;
    private final AuthAdmissionService admission;

    public PasswordController(PasswordService passwords, AuthAdmissionService admission) {
        this.passwords = passwords;
        this.admission = admission;
    }

    private static final String SIX_DIGITS = "[0-9]{6}";
    private static final String CODE_MESSAGE = "A code has 6 digits";

    public record ForgotRequest(
            @NotBlank(message = "Enter your email address")
                    @Email(message = "Enter a valid email address")
                    String email) {}

    public record CodeRequest(
            @NotBlank(message = "Enter your email address")
                    @Email(message = "Enter a valid email address")
                    String email,
            @NotNull(message = CODE_MESSAGE) @Pattern(regexp = SIX_DIGITS, message = CODE_MESSAGE)
                    String code) {}

    public record ResetRequest(
            @NotBlank(message = "Enter your email address")
                    @Email(message = "Enter a valid email address")
                    String email,
            @NotNull(message = CODE_MESSAGE) @Pattern(regexp = SIX_DIGITS, message = CODE_MESSAGE)
                    String code,
            @NotBlank(message = "Enter a new password") String newPassword) {}

    public record ChangeRequest(
            @NotBlank(message = "Enter your current password") String currentPassword,
            @NotBlank(message = "Enter a new password") String newPassword) {}

    @PostMapping("/forgot")
    @ApiMessage("If there is an account with this email address, a code is on its way")
    public ResponseEntity<Map<String, Integer>> forgot(@Valid @RequestBody ForgotRequest request) {
        admission.requireIdentity(Action.FORGOT, request.email());
        passwords.sendCode(request.email());
        return ResponseEntity.ok(Map.of("resendAfterSeconds", 60, "validForSeconds", 900));
    }

    @PostMapping("/check")
    @ApiMessage("The code is right")
    public ResponseEntity<Void> check(@Valid @RequestBody CodeRequest request)
            throws IdInvalidException {
        admission.requireIdentity(Action.RESET, request.email());
        passwords.checkCode(request.email(), request.code());
        return ResponseEntity.ok().body(null);
    }

    @PostMapping("/reset")
    @ApiMessage("The password was changed")
    public ResponseEntity<Void> reset(@Valid @RequestBody ResetRequest request)
            throws IdInvalidException {
        admission.requireIdentity(Action.RESET, request.email());
        passwords.reset(request.email(), request.code(), request.newPassword());
        return ResponseEntity.ok().body(null);
    }

    @PostMapping("/change")
    @ApiMessage("The password was changed")
    public ResponseEntity<Void> change(@Valid @RequestBody ChangeRequest request)
            throws IdInvalidException {
        String email =
                SecurityUtils.getCurrentUserLogin()
                        .orElseThrow(() -> new IdInvalidException("User is not logged in"));
        admission.requireIdentity(Action.CHANGE, email);
        passwords.change(email, request.currentPassword(), request.newPassword());
        return ResponseEntity.ok().body(null);
    }
}

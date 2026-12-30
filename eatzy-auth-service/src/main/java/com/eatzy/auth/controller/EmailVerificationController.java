package com.eatzy.auth.controller;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.eatzy.auth.domain.User;
import com.eatzy.auth.service.EmailVerificationService;
import com.eatzy.common.annotation.ApiMessage;
import com.eatzy.common.exception.IdInvalidException;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import lombok.Getter;
import lombok.Setter;

@RestController
@RequestMapping("/api/v1/email")
@Tag(name = "Email Verification", description = "Checks the email address of an account")
public class EmailVerificationController {

    private final EmailVerificationService emailVerificationService;
    private final com.eatzy.auth.service.AuthAdmissionService admission;

    public EmailVerificationController(EmailVerificationService emailVerificationService,
            com.eatzy.auth.service.AuthAdmissionService admission) {
        this.emailVerificationService = emailVerificationService;
        this.admission=admission;
    }

    @PostMapping("/verify-otp")
    @ApiMessage("Verify an email address with a code")
    @Operation(summary = "Verify an email address with a code", description = "Verifies the email address with the 6-digit code that was sent to it. "
            +
            "After that the account is active (isActive = true).")
    public ResponseEntity<VerificationResponse> verifyEmailWithOtp(
            @Valid @RequestBody VerifyOtpRequest request)
            throws IdInvalidException {

        admission.requireIdentity(com.eatzy.auth.service.AuthAdmissionService.Action.VERIFY,request.getEmail());
        User user = emailVerificationService.verifyEmail(request.getEmail(), request.getOtpCode());

        VerificationResponse response = new VerificationResponse();
        response.setSuccess(true);
        response.setMessage("Your email address is verified, and your account is active!");
        response.setEmail(user.getEmail());
        response.setUserName(user.getName());

        return ResponseEntity.ok(response);
    }

    @PostMapping("/resend")
    @ApiMessage("Send the code again")
    @Operation(summary = "Send the code again", description = "Sends a new code to an account that is not active yet. "
            +
            "It can be sent again after 1 minute.")
    public ResponseEntity<String> resendVerification(@Valid @RequestBody ResendRequest request)
            throws IdInvalidException {

        admission.requireIdentity(com.eatzy.auth.service.AuthAdmissionService.Action.RESEND,request.getEmail());
        emailVerificationService.resendVerificationEmail(request.getEmail());

        return ResponseEntity.ok("The code is on its way. Please check your mailbox.");
    }

    @GetMapping("/check")
    @ApiMessage("Check whether an email address is verified")
    @Operation(summary = "Check the verification", description = "Tells whether the email address is verified.")
    public ResponseEntity<CheckResponse> checkVerification(
            @RequestParam(name = "email", required = false) String email) {

        if(email!=null && !email.isBlank()) admission.requireIdentity(com.eatzy.auth.service.AuthAdmissionService.Action.CHECK,email);
        boolean isVerified = emailVerificationService.isEmailVerified(email);

        CheckResponse response = new CheckResponse();
        response.setEmail(email);
        response.setVerified(isVerified);
        response.setMessage(isVerified ? "This email address is verified" : "This email address is not verified yet");

        return ResponseEntity.ok(response);
    }

    @Getter
    @Setter
    public static class VerifyOtpRequest {
        @Email(message = "Enter a valid email address")
        @NotBlank(message = "Enter an email address")
        private String email;

        @NotBlank(message = "Enter the code")
        @jakarta.validation.constraints.Pattern(regexp = "[0-9]{6}")
        private String otpCode;
    }

    @Getter
    @Setter
    public static class ResendRequest {
        @Email(message = "Enter a valid email address")
        @NotBlank(message = "Enter an email address")
        private String email;
    }

    @Getter
    @Setter
    public static class VerificationResponse {
        private Boolean success;
        private String message;
        private String email;
        private String userName;
    }

    @Getter
    @Setter
    public static class CheckResponse {
        private String email;
        private Boolean verified;
        private String message;
    }
}

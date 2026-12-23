package com.eatzy.auth.service;

/** Contains only a public status and retry delay; never carries credential or Redis details. */
public final class AuthAdmissionException extends RuntimeException {
    private final int status;
    private final long retryAfterSeconds;

    public AuthAdmissionException(int status, long retryAfterSeconds) {
        super(
                status == 429
                        ? "Too many authentication requests"
                        : "Authentication temporarily unavailable");
        this.status = status;
        this.retryAfterSeconds = retryAfterSeconds;
    }

    public int status() {
        return status;
    }

    public long retryAfterSeconds() {
        return retryAfterSeconds;
    }
}

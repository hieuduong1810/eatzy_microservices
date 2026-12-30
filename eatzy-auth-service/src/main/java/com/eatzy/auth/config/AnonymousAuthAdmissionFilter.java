package com.eatzy.auth.config;

import com.eatzy.auth.service.AuthAdmissionException;
import com.eatzy.auth.service.AuthAdmissionService;
import com.eatzy.auth.service.AuthAdmissionService.Action;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.concurrent.Semaphore;

/** No IP headers are trusted. Budgets apply equally through Gateway and direct service access. */
public final class AnonymousAuthAdmissionFilter extends OncePerRequestFilter {
    private final AuthAdmissionService admission;
    private final Semaphore slots;

    public AnonymousAuthAdmissionFilter(AuthAdmissionService admission, int maximumInFlight) {
        if (maximumInFlight < 1 || maximumInFlight > 256)
            throw new IllegalArgumentException("Auth maximum in-flight must be 1..256");
        this.admission = admission;
        slots = new Semaphore(maximumInFlight);
    }

    @Override
    protected void doFilterInternal(
            HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        Action action = action(request);
        if (action == null) {
            chain.doFilter(request, response);
            return;
        }
        if (!slots.tryAcquire()) {
            reject(response, new AuthAdmissionException(429, 1));
            return;
        }
        try {
            admission.requireGlobal(action);
            chain.doFilter(request, response);
        } catch (AuthAdmissionException ex) {
            reject(response, ex);
        } finally {
            slots.release();
        }
    }

    private static Action action(HttpServletRequest request) {
        String path = request.getRequestURI().substring(request.getContextPath().length());
        if ("POST".equals(request.getMethod()))
            return switch (path) {
                case "/api/v1/auth/login" -> Action.LOGIN;
                case "/api/v1/auth/register", "/api/v1/auth/register/driver", "/api/v1/auth/register/restaurant" -> Action.REGISTER;
                case "/api/v1/auth/password/forgot" -> Action.FORGOT;
                case "/api/v1/auth/password/check", "/api/v1/auth/password/reset" -> Action.RESET;
                case "/api/v1/email/verify-otp" -> Action.VERIFY;
                case "/api/v1/email/resend" -> Action.RESEND;
                default -> null;
            };
        if ("GET".equals(request.getMethod()))
            return switch (path) {
                case "/api/v1/auth/refresh" -> Action.REFRESH;
                case "/api/v1/email/check" -> Action.CHECK;
                default -> null;
            };
        return null;
    }

    private static void reject(HttpServletResponse response, AuthAdmissionException ex)
            throws IOException {
        response.setStatus(ex.status());
        response.setHeader("Retry-After", Long.toString(ex.retryAfterSeconds()));
        response.setContentType("application/json");
        response.getWriter()
                .write(
                        "{\"statusCode\":"
                                + ex.status()
                                + ",\"error\":\""
                                + (ex.status() == 429 ? "Too Many Requests" : "Service Unavailable")
                                + "\",\"message\":\""
                                + ex.getMessage()
                                + "\",\"data\":null}");
    }
}

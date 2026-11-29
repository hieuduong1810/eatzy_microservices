package com.eatzy.auth.util;

import com.eatzy.common.exception.IdInvalidException;
import jakarta.servlet.http.HttpServletRequest;
import java.util.Set;

/** App context selects a cookie jar only; it never grants a role or permission. */
public final class RefreshCookies {
    public static final String APP_HEADER = "X-Eatzy-App";
    private static final Set<String> APPS =
            Set.of("customer", "driver", "restaurant", "admin", "super-admin");

    private RefreshCookies() {}

    public static String name(String app) throws IdInvalidException {
        if (app == null) return "refresh_token";
        if (!APPS.contains(app)) throw new IdInvalidException("Unknown app context");
        return "refresh_token_" + app;
    }

    public static String read(HttpServletRequest request, String app) throws IdInvalidException {
        String name = name(app);
        String token = null;
        if (request.getCookies() != null) {
            for (var cookie : request.getCookies()) {
                if (name.equals(cookie.getName())) {
                    if (token != null) throw new IdInvalidException("Ambiguous refresh cookie");
                    token = cookie.getValue();
                }
            }
        }
        // Never fall back to another app or the legacy cookie.
        if (token == null || token.isBlank())
            throw new IdInvalidException("Refresh cookie is required; sign in again");
        return token;
    }
}

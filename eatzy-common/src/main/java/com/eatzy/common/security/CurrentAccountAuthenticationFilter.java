package com.eatzy.common.security;

import com.fasterxml.jackson.databind.*;

import jakarta.servlet.*;
import jakarta.servlet.http.*;

import org.springframework.core.env.Environment;
import org.springframework.http.*;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.client.*;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.net.URI;
import java.time.*;
import java.util.*;
import java.util.concurrent.Semaphore;

/**
 * Rechecks account identity/role with Auth, with at most two seconds of local staleness. An administrator gets the areas
 * they look after ({@link AdminArea}) for the request; the token does not carry them, so a change counts at once.
 */
public final class CurrentAccountAuthenticationFilter extends OncePerRequestFilter {
    private record Account(long id, String role, Set<AdminArea> areas, Instant until) {}

    private final RestTemplate http;
    private final URI endpoint;
    private final Clock clock;
    private final ObjectMapper json = new ObjectMapper();
    private final Semaphore lookups = new Semaphore(16, true);
    private final Map<String, Account> accounts =
            Collections.synchronizedMap(
                    new LinkedHashMap<>(128, .75f, true) {
                        @Override
                        protected boolean removeEldestEntry(Map.Entry<String, Account> entry) {
                            return size() > 10000;
                        }
                    });

    public CurrentAccountAuthenticationFilter(Environment environment) {
        this(
                client(),
                URI.create(environment.getRequiredProperty("app.jwks.uri"))
                        .resolve("/api/v1/auth/account"),
                Clock.systemUTC());
    }

    CurrentAccountAuthenticationFilter(RestTemplate http, URI endpoint, Clock clock) {
        this.http = http;
        this.endpoint = endpoint;
        this.clock = clock;
    }

    private static RestTemplate client() {
        var factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(500);
        factory.setReadTimeout(1000);
        return new RestTemplate(factory);
    }

    @Override
    protected void doFilterInternal(
            HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        var authentication = SecurityContextHolder.getContext().getAuthentication();
        if (!(authentication instanceof JwtAuthenticationToken token)) {
            chain.doFilter(request, response);
            return;
        }
        try {
            var jwt = token.getToken();
            String cacheKey = java.util.HexFormat.of().formatHex(digest(jwt.getTokenValue()));
            Account account = accounts.get(cacheKey);
            if (account == null || !account.until().isAfter(clock.instant())) {
                account = load(jwt.getTokenValue());
                accounts.put(cacheKey, account);
            }
            Object claim = jwt.getClaim("user");
            long userId =
                    claim instanceof Map<?, ?> user
                            ? new java.math.BigDecimal(Objects.toString(user.get("id"), ""))
                                    .longValueExact()
                            : -1;
            var roles =
                    token.getAuthorities().stream()
                            .map(a -> a.getAuthority())
                            .filter(a -> a.startsWith("ROLE_"))
                            .collect(java.util.stream.Collectors.toSet());
            if (account.id() != userId || !roles.equals(Set.of(account.role())))
                throw new Unauthorized();
            if (!account.areas().isEmpty()) {
                var authorities =
                        new ArrayList<org.springframework.security.core.GrantedAuthority>(
                                token.getAuthorities());
                for (AdminArea area : account.areas())
                    authorities.add(
                            new org.springframework.security.core.authority
                                    .SimpleGrantedAuthority(area.authority()));
                var context = SecurityContextHolder.createEmptyContext();
                context.setAuthentication(
                        new JwtAuthenticationToken(jwt, authorities, token.getName()));
                SecurityContextHolder.setContext(context);
            }
        } catch (Unauthorized | ArithmeticException | NumberFormatException denied) {
            SecurityContextHolder.clearContext();
            error(response, 401, "Account or role is no longer authorized");
            return;
        } catch (RuntimeException unavailable) {
            SecurityContextHolder.clearContext();
            error(response, 503, "Account validation is unavailable; retry later");
            return;
        }
        chain.doFilter(request, response);
    }

    private byte[] digest(String token) {
        try {
            return java.security.MessageDigest.getInstance("SHA-256")
                    .digest(token.getBytes(java.nio.charset.StandardCharsets.UTF_8));
        } catch (java.security.NoSuchAlgorithmException impossible) {
            throw new IllegalStateException(impossible);
        }
    }

    private Account load(String bearer) {
        long deadline = System.nanoTime() + java.util.concurrent.TimeUnit.SECONDS.toNanos(2);
        try {
            if (!lookups.tryAcquire(500, java.util.concurrent.TimeUnit.MILLISECONDS))
                throw new IllegalStateException("Account validation is busy");
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Account validation was interrupted", interrupted);
        }
        try {
            return http.execute(
                    endpoint,
                    HttpMethod.GET,
                    r -> r.getHeaders().setBearerAuth(bearer),
                    r -> {
                        var body = new java.io.ByteArrayOutputStream();
                        byte[] buffer = new byte[4096];
                        int read;
                        while ((read = r.getBody().read(buffer)) != -1) {
                            if (System.nanoTime() > deadline || body.size() + read > 65536)
                                throw new IllegalStateException("Account response exceeds budget");
                            body.write(buffer, 0, read);
                        }
                        byte[] bytes = body.toByteArray();
                        JsonNode user = json.readTree(bytes).path("data").path("user"),
                                role = user.path("role");
                        String name = role.path("name").asText("").trim().toUpperCase(Locale.ROOT);
                        if (name.startsWith("ROLE_")) name = name.substring(5);
                        long id = user.path("id").asLong(-1);
                        // The authenticated /auth/account endpoint rejects inactive/blocked
                        // accounts.
                        if (!role.path("active").asBoolean(false)
                                || id <= 0
                                || !Set.of("ADMIN", "RESTAURANT", "DRIVER", "CUSTOMER")
                                        .contains(name)) throw new Unauthorized();
                        return new Account(
                                id,
                                "ROLE_" + name,
                                "ADMIN".equals(name)
                                        ? areas(user.path("adminAreas"))
                                        : Set.of(),
                                clock.instant().plusSeconds(2));
                    });
        } catch (HttpClientErrorException.Unauthorized
                | HttpClientErrorException.Forbidden denied) {
            throw new Unauthorized();
        } finally {
            lookups.release();
        }
    }

    /** A name this service does not know yet gives nothing. */
    private static Set<AdminArea> areas(JsonNode names) {
        var areas = EnumSet.noneOf(AdminArea.class);
        for (AdminArea area : AdminArea.values())
            for (JsonNode name : names) if (area.name().equals(name.asText())) areas.add(area);
        return areas;
    }

    private void error(HttpServletResponse response, int code, String message) throws IOException {
        response.setStatus(code);
        response.setContentType("application/json");
        response.setCharacterEncoding("UTF-8");
        if (code == 401) response.setHeader("WWW-Authenticate", "Bearer error=\"invalid_token\"");
        var body =
                json.createObjectNode()
                        .put("statusCode", code)
                        .put("error", code == 401 ? "Unauthorized" : "Service Unavailable")
                        .put("message", message);
        body.putNull("data");
        json.writeValue(response.getWriter(), body);
    }

    private static final class Unauthorized extends RuntimeException {}
}

package com.eatzy.communication.config;

import com.eatzy.communication.designpattern.adapter.AuthServiceClient;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.messaging.MessagingException;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.*;

import java.time.*;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Server-owned session identities. Account lookups are cached for at most five seconds, including
 * outbound delivery.
 */
@Component
public class WebSocketSessionRegistry {
    public static final class Session {
        final String email;
        final Long userId;
        final String loginSession;
        final Instant expires;
        final Set<String> authorities;
        final Map<String, String> subscriptions = new ConcurrentHashMap<>();
        long window;
        int received;

        Session(String email, Long userId, String loginSession, Instant expires, Set<String> authorities) {
            this.email = email;
            this.userId = userId;
            this.loginSession=loginSession;
            this.expires = expires;
            this.authorities = authorities;
        }

        public Long userId() {
            return userId;
        }

        public boolean matches(String email, String authority) {
            return this.email.equals(email) && authorities.contains(authority);
        }

        synchronized void received(Instant now) {
            long second = now.getEpochSecond();
            if (window != second) {
                window = second;
                received = 0;
            }
            if (++received > 30) throw new MessagingException("Socket message rate exceeded");
        }
    }

    private record Account(Long id, boolean active, String authority, String loginSession, Instant expires) {}

    private final Map<String, Session> identities = new ConcurrentHashMap<>();
    private final Map<String, WebSocketSession> sockets = new ConcurrentHashMap<>();
    private final Map<String, Account> accounts = new ConcurrentHashMap<>();
    private final AuthServiceClient auth;
    private final Clock clock;

    @Autowired
    public WebSocketSessionRegistry(AuthServiceClient auth) {
        this(auth, Clock.systemUTC());
    }

    public WebSocketSessionRegistry(AuthServiceClient auth, Clock clock) {
        this.auth = auth;
        this.clock = clock;
    }

    public Session authenticate(String id, Jwt jwt) {
        if (id == null
                || jwt.getSubject() == null
                || !"access".equals(jwt.getClaimAsString("token_use"))
                || jwt.getClaimAsString("session_id")==null
                || jwt.getClaimAsString("session_id").length()!=36
                || jwt.getExpiresAt() == null
                || !jwt.getExpiresAt().isAfter(clock.instant())
                || identities.size() >= 5000)
            throw new MessagingException("Valid access token and session required");
        Object claim = jwt.getClaim("user");
        Long userId = null;
        try {
            if (claim instanceof Map<?, ?> user)
                userId =
                        new java.math.BigDecimal(Objects.toString(user.get("id"), ""))
                                .longValueExact();
        } catch (RuntimeException invalid) {
            throw new MessagingException("Invalid user identity");
        }
        if (userId == null || userId <= 0) throw new MessagingException("Invalid user identity");
        Set<String> authorities = new HashSet<>();
        if (jwt.getClaim("permission") instanceof List<?> list)
            for (Object role : list) if (role instanceof String s) authorities.add(s);
        Session session =
                new Session(jwt.getSubject(), userId, jwt.getClaimAsString("session_id"), jwt.getExpiresAt(), Set.copyOf(authorities));
        checkAccount(session);
        if (identities.putIfAbsent(id, session) != null)
            throw new MessagingException("Session already authenticated");
        return session;
    }

    public Session require(String id) {
        Session session = id == null ? null : identities.get(id);
        if (session == null) throw new MessagingException("Authenticated session required");
        try {
            if (!session.expires.isAfter(clock.instant()))
                throw new MessagingException("Session token expired");
            checkAccount(session);
            return session;
        } catch (RuntimeException denied) {
            close(id);
            throw new MessagingException("Session is no longer authorized");
        }
    }

    private void checkAccount(Session session) {
        Account account =
                accounts.compute(
                        session.email,
                        (email, old) -> {
                            if (old != null && old.expires().isAfter(clock.instant())) return old;
                            try {
                                Map<String, Object> user = auth.getSessionStatus(session.userId);
                                Long id =
                                        user == null
                                                ? null
                                                : new java.math.BigDecimal(
                                                                Objects.toString(
                                                                        user.get("id"), ""))
                                                        .longValueExact();
                                boolean active =
                                        user != null && Boolean.TRUE.equals(user.get("isActive"));
                                String authority = null;
                                if (user != null
                                        && user.get("role") instanceof Map<?, ?> role
                                        && Boolean.TRUE.equals(role.get("active"))) {
                                    String name =
                                            Objects.toString(role.get("name"), "")
                                                    .trim()
                                                    .toUpperCase(Locale.ROOT);
                                    authority = name.startsWith("ROLE_") ? name : "ROLE_" + name;
                                }
                                return new Account(
                                        id, active, authority, user==null?null:Objects.toString(user.get("sessionId"),null), clock.instant().plusSeconds(5));
                            } catch (RuntimeException failure) {
                                return new Account(
                                        null, false, null, null, clock.instant().plusSeconds(5));
                            }
                        });
        if (!account.active()
                || !session.userId.equals(account.id())
                || !session.loginSession.equals(account.loginSession())
                || account.authority() == null
                || !session.authorities.contains(account.authority()))
            throw new MessagingException("Account or role is no longer authorized");
    }

    public void opened(WebSocketSession socket) {
        if (sockets.size() >= 5000) {
            try {
                socket.close(CloseStatus.POLICY_VIOLATION);
            } catch (Exception ignored) {
            }
            return;
        }
        sockets.put(socket.getId(), socket);
    }

    public void removed(String id) {
        if (id != null) {
            identities.remove(id);
            sockets.remove(id);
        }
    }

    public void close(String id) {
        if (id == null) return;
        identities.remove(id);
        WebSocketSession socket = sockets.remove(id);
        if (socket != null)
            try {
                socket.close(CloseStatus.POLICY_VIOLATION);
            } catch (Exception ignored) {
            }
    }

    @Scheduled(fixedDelay = 1000)
    public void expireSessions() {
        identities.forEach(
                (id, session) -> {
                    if (!session.expires.isAfter(clock.instant())) close(id);
                });
        accounts.entrySet()
                .removeIf(
                        entry ->
                                entry.getValue()
                                        .expires()
                                        .plusSeconds(5)
                                        .isBefore(clock.instant()));
    }
}

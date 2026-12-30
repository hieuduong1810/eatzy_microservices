package com.eatzy.common.security;

import static org.assertj.core.api.Assertions.*;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.*;
import static org.springframework.test.web.client.response.MockRestResponseCreators.*;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.*;
import org.springframework.mock.web.*;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestTemplate;

import java.net.URI;
import java.time.*;
import java.util.*;

class CurrentAccountAuthenticationFilterTest {
    @Test
    void aShortBurstWaitsForBoundedValidationCapacityInsteadOfRejectingValidAccounts()
            throws Exception {
        var entered = new java.util.concurrent.CountDownLatch(16);
        var release = new java.util.concurrent.CountDownLatch(1);
        var active = new java.util.concurrent.atomic.AtomicInteger();
        var maximum = new java.util.concurrent.atomic.AtomicInteger();
        var upstream = org.mockito.Mockito.mock(RestTemplate.class);
        org.mockito.Mockito.when(
                        upstream.execute(
                                org.mockito.ArgumentMatchers.eq(uri),
                                org.mockito.ArgumentMatchers.eq(HttpMethod.GET),
                                org.mockito.ArgumentMatchers.any(org.springframework.web.client.RequestCallback.class),
                                org.mockito.ArgumentMatchers.any(org.springframework.web.client.ResponseExtractor.class)))
                .thenAnswer(invocation -> {
                    maximum.accumulateAndGet(active.incrementAndGet(), Math::max);
                    entered.countDown();
                    try {
                        assertThat(release.await(10, java.util.concurrent.TimeUnit.SECONDS)).isTrue();
                        var response = new org.springframework.mock.http.client.MockClientHttpResponse(
                                body(1, "CUSTOMER", true).getBytes(java.nio.charset.StandardCharsets.UTF_8), HttpStatus.OK);
                        org.springframework.web.client.ResponseExtractor<?> extractor = invocation.getArgument(3);
                        return extractor.extractData(response);
                    } finally { active.decrementAndGet(); }
                });
        filter = new CurrentAccountAuthenticationFilter(upstream, uri, time);
        var workers = java.util.concurrent.Executors.newFixedThreadPool(17);
        var requests = new ArrayList<java.util.concurrent.Future<Integer>>();
        try {
            for (int i = 0; i < 16; i++) {
                final String bearer = "burst-" + i;
                requests.add(workers.submit(() -> {
                    login(1, "CUSTOMER", bearer);
                    try { return request().getStatus(); }
                    finally { SecurityContextHolder.clearContext(); }
                }));
            }
            assertThat(entered.await(5, java.util.concurrent.TimeUnit.SECONDS)).isTrue();
            var waiting = workers.submit(() -> {
                login(1, "CUSTOMER", "burst-17");
                try { return request().getStatus(); }
                finally { SecurityContextHolder.clearContext(); }
            });
            assertThatThrownBy(() -> waiting.get(100, java.util.concurrent.TimeUnit.MILLISECONDS))
                    .isInstanceOf(java.util.concurrent.TimeoutException.class);
            release.countDown();
            requests.add(waiting);
            for (var request : requests)
                assertThat(request.get(5, java.util.concurrent.TimeUnit.SECONDS)).isEqualTo(200);
            assertThat(maximum.get()).isEqualTo(16);
        } finally {
            release.countDown();
            workers.shutdownNow();
        }
    }
    static class Time extends Clock {
        Instant now = Instant.parse("2026-10-29T00:00:00Z");

        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        public Clock withZone(ZoneId z) {
            return this;
        }

        public Instant instant() {
            return now;
        }
    }

    Time time = new Time();
    RestTemplate http = new RestTemplate();
    MockRestServiceServer server = MockRestServiceServer.bindTo(http).build();
    URI uri = URI.create("https://auth.invalid/api/v1/auth/account");
    CurrentAccountAuthenticationFilter filter =
            new CurrentAccountAuthenticationFilter(http, uri, time);

    @AfterEach
    void clear() {
        SecurityContextHolder.clearContext();
    }

    void login(long id, String role) {
        login(id, role, "synthetic-bearer");
    }

    void login(long id, String role, String bearer) {
        var jwt =
                Jwt.withTokenValue(bearer)
                        .subject("user@invalid.test")
                        .header("alg", "RS256")
                        .claim("user", Map.of("id", id))
                        .build();
        SecurityContextHolder.getContext()
                .setAuthentication(
                        new JwtAuthenticationToken(
                                jwt, List.of(new SimpleGrantedAuthority("ROLE_" + role))));
    }

    @Test
    void aDifferentBearerCannotBorrowAnotherSessionCachedAuthorization() throws Exception {
        server.expect(requestTo(uri))
                .andRespond(withSuccess(body(1, "CUSTOMER", true), MediaType.APPLICATION_JSON));
        server.expect(requestTo(uri)).andRespond(withStatus(HttpStatus.UNAUTHORIZED));
        login(1, "CUSTOMER", "session-one");
        assertThat(request().getStatus()).isEqualTo(200);
        login(1, "CUSTOMER", "session-two");
        assertThat(request().getStatus()).isEqualTo(401);
        server.verify();
    }

    String body(long id, String role, boolean active) {
        return "{\"data\":{\"user\":{\"id\":"
                + id
                + ",\"role\":{\"name\":\""
                + role
                + "\",\"active\":"
                + active
                + "}}}}";
    }

    MockHttpServletResponse request() throws Exception {
        var response = new MockHttpServletResponse();
        filter.doFilter(
                new MockHttpServletRequest("GET", "/api/v1/orders"),
                response,
                (r, s) -> s.getWriter().write("allowed"));
        return response;
    }

    @Test
    void cacheIsRecheckedAfterTwoSecondsAndRevokedAccountIsRejected() throws Exception {
        server.expect(requestTo(uri))
                .andExpect(header("Authorization", "Bearer synthetic-bearer"))
                .andRespond(withSuccess(body(1, "CUSTOMER", true), MediaType.APPLICATION_JSON));
        server.expect(requestTo(uri)).andRespond(withStatus(HttpStatus.UNAUTHORIZED));
        login(1, "CUSTOMER");
        assertThat(request().getContentAsString()).isEqualTo("allowed");
        time.now = time.now.plusMillis(1999);
        assertThat(request().getContentAsString()).isEqualTo("allowed");
        time.now = time.now.plusMillis(1);
        assertThat(request().getStatus()).isEqualTo(401);
        assertThat(SecurityContextHolder.getContext().getAuthentication()).isNull();
        server.verify();
    }

    @Test
    void roleChangeRejectsAnOtherwiseValidSignedToken() throws Exception {
        server.expect(requestTo(uri))
                .andRespond(withSuccess(body(1, "CUSTOMER", true), MediaType.APPLICATION_JSON));
        login(1, "ADMIN");
        assertThat(request().getStatus()).isEqualTo(401);
    }

    @Test
    void mismatchedUserIdAndDisabledRoleAreRejected() throws Exception {
        server.expect(requestTo(uri))
                .andRespond(withSuccess(body(2, "CUSTOMER", true), MediaType.APPLICATION_JSON));
        login(1, "CUSTOMER");
        assertThat(request().getStatus()).isEqualTo(401);
    }

    @Test
    void inactiveRoleIsRejected() throws Exception {
        server.expect(requestTo(uri))
                .andRespond(withSuccess(body(1, "CUSTOMER", false), MediaType.APPLICATION_JSON));
        login(1, "CUSTOMER");
        assertThat(request().getStatus()).isEqualTo(401);
    }

    @Test
    void authOutageFailsClosedWithSanitized503Envelope() throws Exception {
        server.expect(requestTo(uri)).andRespond(withServerError());
        login(1, "CUSTOMER");
        var response = request();
        assertThat(response.getStatus()).isEqualTo(503);
        assertThat(response.getContentAsString())
                .contains("\"data\":null")
                .doesNotContain("synthetic-bearer", "auth.invalid");
    }

    @Test
    void oversizedAuthResponseCannotConsumeAnUnboundedBody() throws Exception {
        server.expect(requestTo(uri))
                .andRespond(withSuccess(" ".repeat(65537), MediaType.APPLICATION_JSON));
        login(1, "CUSTOMER");
        assertThat(request().getStatus()).isEqualTo(503);
    }

    @Test
    void anonymousRequestsAndServerCredentialsDoNotCallAuth() throws Exception {
        assertThat(request().getContentAsString()).isEqualTo("allowed");
        SecurityContextHolder.getContext()
                .setAuthentication(
                        new org.springframework.security.authentication
                                .UsernamePasswordAuthenticationToken(
                                "eatzy-order-service",
                                null,
                                List.of(new SimpleGrantedAuthority("ROLE_INTERNAL_ORDER"))));
        assertThat(request().getContentAsString()).isEqualTo("allowed");
        server.verify();
    }

    private String admin(String areas) {
        return "{\"data\":{\"user\":{\"id\":1,\"adminAreas\":" + areas
                + ",\"role\":{\"name\":\"ADMIN\",\"active\":true}}}}";
    }

    private List<String> grantedTo(String role, String account) throws Exception {
        server.expect(requestTo(uri)).andRespond(withSuccess(account, MediaType.APPLICATION_JSON));
        login(1, role);
        var granted = new java.util.ArrayList<String>();
        filter.doFilter(
                new org.springframework.mock.web.MockHttpServletRequest(),
                new org.springframework.mock.web.MockHttpServletResponse(),
                (request, response) ->
                        SecurityContextHolder.getContext().getAuthentication().getAuthorities()
                                .forEach(authority -> granted.add(authority.getAuthority())));
        return granted;
    }

    @Test
    void anAdministratorGetsOnlyTheAreasOfTheAccountAndNoneThatAreUnknown() throws Exception {
        assertThat(grantedTo("ADMIN", admin("[\"FINANCE\",\"DRIVERS\",\"SOMETHING_NEW\"]")))
                .containsExactlyInAnyOrder("ROLE_ADMIN", "AREA_FINANCE", "AREA_DRIVERS");
    }

    @Test
    void anAdministratorWithoutAreasCanDoNothing() throws Exception {
        assertThat(grantedTo("ADMIN", body(1, "ADMIN", true))).containsExactly("ROLE_ADMIN");
    }

    @Test
    void areasOfAnybodyElseAreIgnored() throws Exception {
        assertThat(grantedTo("CUSTOMER", admin("[\"FINANCE\"]").replace("ADMIN", "CUSTOMER")))
                .containsExactly("ROLE_CUSTOMER");
    }
}

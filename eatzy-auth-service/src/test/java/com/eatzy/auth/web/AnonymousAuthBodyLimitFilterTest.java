package com.eatzy.auth.web;

import static org.assertj.core.api.Assertions.assertThat;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.mock.web.*;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicBoolean;

class AnonymousAuthBodyLimitFilterTest {
    final AnonymousAuthBodyLimitFilter filter = new AnonymousAuthBodyLimitFilter();

    @ParameterizedTest
    @ValueSource(strings = {"/api/v1/auth/login", "/api/v1/auth/register",
            "/api/v1/auth/register/driver", "/api/v1/auth/register/restaurant", "/api/v1/auth/password/forgot",
            "/api/v1/auth/password/check", "/api/v1/auth/password/reset", "/api/v1/auth/password/change",
            "/api/v1/email/verify-otp", "/api/v1/email/resend"})
    void publicCommandsRejectOversizeBeforeTheirHandler(String path) throws Exception {
        var request = new MockHttpServletRequest("POST", path);
        request.setContent(new byte[AnonymousAuthBodyLimitFilter.MAX_BYTES + 1]);
        var response = new MockHttpServletResponse();
        var chain = new MockFilterChain();
        filter.doFilter(request, response, chain);
        assertThat(response.getStatus()).isEqualTo(413);
        assertThat(response.getContentAsString()).contains("\"statusCode\":413");
        assertThat(chain.getRequest()).isNull();
    }

    @Test
    void unknownLengthCannotBypassTheLimit() throws Exception {
        var request = new MockHttpServletRequest("POST", "/api/v1/auth/register") {
            @Override public long getContentLengthLong() { return -1; }
        };
        request.setContent(new byte[AnonymousAuthBodyLimitFilter.MAX_BYTES + 1]);
        var response = new MockHttpServletResponse();
        var chain = new MockFilterChain();
        filter.doFilter(request, response, chain);
        assertThat(response.getStatus()).isEqualTo(413);
        assertThat(chain.getRequest()).isNull();
    }

    @Test
    void smallUtf8RegistrationIsForwardedUnchangedAndUploadsAreOutsideThisScope() throws Exception {
        byte[] body = "{\"name\":\"Người dùng demo\"}".getBytes(StandardCharsets.UTF_8);
        var request = new MockHttpServletRequest("POST", "/api/v1/auth/register");
        request.setContent(body);
        filter.doFilter(request, new MockHttpServletResponse(), (req, res) ->
                assertThat(req.getInputStream().readAllBytes()).isEqualTo(body));
        var upload = new MockHttpServletRequest("POST", "/api/v1/uploads");
        upload.setContent(new byte[AnonymousAuthBodyLimitFilter.MAX_BYTES + 1]);
        var called = new AtomicBoolean();
        filter.doFilter(upload, new MockHttpServletResponse(), (req, res) -> called.set(true));
        assertThat(called).isTrue();
    }
}

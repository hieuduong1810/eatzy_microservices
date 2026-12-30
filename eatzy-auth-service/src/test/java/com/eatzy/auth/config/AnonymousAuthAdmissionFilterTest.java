package com.eatzy.auth.config;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

import com.eatzy.auth.service.*;

import jakarta.servlet.ServletException;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.mock.web.*;

class AnonymousAuthAdmissionFilterTest {
    @ParameterizedTest
    @CsvSource({
        "POST,/api/v1/auth/login,LOGIN",
        "POST,/api/v1/auth/register,REGISTER",
        "POST,/api/v1/auth/register/driver,REGISTER",
        "POST,/api/v1/auth/register/restaurant,REGISTER",
        "POST,/api/v1/auth/password/forgot,FORGOT",
        "POST,/api/v1/auth/password/check,RESET",
        "POST,/api/v1/auth/password/reset,RESET",
        "POST,/api/v1/email/verify-otp,VERIFY",
        "POST,/api/v1/email/resend,RESEND",
        "GET,/api/v1/email/check,CHECK",
        "GET,/api/v1/auth/refresh,REFRESH"
    })
    void everyAnonymousCredentialRouteHasAGlobalBudget(
            String method, String path, AuthAdmissionService.Action action) throws Exception {
        var admission = mock(AuthAdmissionService.class);
        var chain = new MockFilterChain();
        var request = new MockHttpServletRequest(method, path);
        request.addHeader("X-Forwarded-For", "spoofed-client");
        new AnonymousAuthAdmissionFilter(admission, 1)
                .doFilter(request, new MockHttpServletResponse(), chain);
        verify(admission).requireGlobal(action);
        assertThat(chain.getRequest()).isSameAs(request);
    }

    @Test
    void preflightAndProtectedRoutesDoNotConsumeAnonymousBudgets() throws Exception {
        var admission = mock(AuthAdmissionService.class);
        var filter = new AnonymousAuthAdmissionFilter(admission, 1);
        filter.doFilter(
                new MockHttpServletRequest("OPTIONS", "/api/v1/auth/login"),
                new MockHttpServletResponse(),
                new MockFilterChain());
        filter.doFilter(
                new MockHttpServletRequest("GET", "/api/v1/auth/account"),
                new MockHttpServletResponse(),
                new MockFilterChain());
        verifyNoInteractions(admission);
    }

    @Test
    void quotaAndRedisOutageHavePublicEnvelopeAndRetryHeader() throws Exception {
        for (int status : new int[] {429, 503}) {
            var admission = mock(AuthAdmissionService.class);
            doThrow(new AuthAdmissionException(status, 5))
                    .when(admission)
                    .requireGlobal(AuthAdmissionService.Action.LOGIN);
            var response = new MockHttpServletResponse();
            var chain = new MockFilterChain();
            new AnonymousAuthAdmissionFilter(admission, 1)
                    .doFilter(
                            new MockHttpServletRequest("POST", "/api/v1/auth/login"),
                            response,
                            chain);
            assertThat(response.getStatus()).isEqualTo(status);
            assertThat(response.getHeader("Retry-After")).isEqualTo("5");
            assertThat(response.getContentAsString())
                    .contains("\"statusCode\":" + status, "\"data\":null");
            assertThat(chain.getRequest()).isNull();
        }
    }

    @Test
    void saturatedSlotRejectsBeforeRedisAndIsReleasedAfterFailure() throws Exception {
        var admission = mock(AuthAdmissionService.class);
        var filter = new AnonymousAuthAdmissionFilter(admission, 1);
        var nested = new MockHttpServletResponse();
        assertThatThrownBy(
                        () ->
                                filter.doFilter(
                                        new MockHttpServletRequest("POST", "/api/v1/auth/login"),
                                        new MockHttpServletResponse(),
                                        (request, response) -> {
                                            filter.doFilter(
                                                    new MockHttpServletRequest(
                                                            "POST", "/api/v1/auth/register"),
                                                    nested,
                                                    new MockFilterChain());
                                            throw new ServletException("controller failure");
                                        }))
                .isInstanceOf(ServletException.class);
        assertThat(nested.getStatus()).isEqualTo(429);
        var chain = new MockFilterChain();
        var request = new MockHttpServletRequest("POST", "/api/v1/auth/login");
        filter.doFilter(request, new MockHttpServletResponse(), chain);
        assertThat(chain.getRequest()).isSameAs(request);
        verify(admission, times(2)).requireGlobal(AuthAdmissionService.Action.LOGIN);
        verify(admission, never()).requireGlobal(AuthAdmissionService.Action.REGISTER);
    }
}

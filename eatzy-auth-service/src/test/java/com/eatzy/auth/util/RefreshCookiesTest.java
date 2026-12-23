package com.eatzy.auth.util;

import static org.assertj.core.api.Assertions.*;

import com.eatzy.common.exception.IdInvalidException;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.mock.web.MockHttpServletRequest;

class RefreshCookiesTest {
    @ParameterizedTest
    @ValueSource(strings = {"customer", "driver", "restaurant", "admin", "super-admin"})
    void allWebAppsReadOnlyTheirOwnCookie(String app) throws Exception {
        var request = new MockHttpServletRequest();
        request.setCookies(new Cookie("refresh_token", "legacy"),
                new Cookie("refresh_token_" + app, "own"));
        assertThat(RefreshCookies.read(request, app)).isEqualTo("own");
    }

    @Test
    void noHeaderRetainsLegacyMobileContract() throws Exception {
        var request = new MockHttpServletRequest();
        request.setCookies(new Cookie("refresh_token_driver", "other"),
                new Cookie("refresh_token", "legacy"));
        assertThat(RefreshCookies.read(request, null)).isEqualTo("legacy");
    }

    @Test
    void missingBlankAndDuplicateCookiesFailClosed() {
        var request = new MockHttpServletRequest();
        assertThatThrownBy(() -> RefreshCookies.read(request, "customer"))
                .isInstanceOf(IdInvalidException.class);
        request.setCookies(new Cookie("refresh_token_customer", ""));
        assertThatThrownBy(() -> RefreshCookies.read(request, "customer"))
                .isInstanceOf(IdInvalidException.class);
        request.setCookies(new Cookie("refresh_token_customer", "one"),
                new Cookie("refresh_token_customer", "two"));
        assertThatThrownBy(() -> RefreshCookies.read(request, "customer"))
                .isInstanceOf(IdInvalidException.class).hasMessage("Ambiguous refresh cookie");
    }

    @ParameterizedTest
    @ValueSource(strings = {"", " driver", "driver ", "DRIVER", "mobile", "customer; Path=/"})
    void unknownNamespaceFailsClosed(String app) {
        assertThatThrownBy(() -> RefreshCookies.name(app))
                .isInstanceOf(IdInvalidException.class).hasMessage("Unknown app context");
    }
}

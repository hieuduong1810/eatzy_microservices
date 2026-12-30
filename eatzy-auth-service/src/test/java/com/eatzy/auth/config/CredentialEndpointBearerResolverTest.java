package com.eatzy.auth.config;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.mock.web.*;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.oauth2.server.resource.web.authentication.BearerTokenAuthenticationFilter;
import jakarta.servlet.http.Cookie;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class CredentialEndpointBearerResolverTest {
    @ParameterizedTest @CsvSource({"GET,/api/v1/auth/refresh","POST,/api/v1/auth/login","POST,/api/v1/auth/register","POST,/api/v1/auth/register/driver","POST,/api/v1/auth/register/restaurant","POST,/api/v1/auth/password/forgot","POST,/api/v1/auth/password/check","POST,/api/v1/auth/password/reset","POST,/api/v1/email/verify-otp","POST,/api/v1/email/resend"})
    void staleBearerCannotPreventPasswordOrCookieAuthentication(String method,String path) throws Exception {
        var manager=mock(AuthenticationManager.class); var filter=new BearerTokenAuthenticationFilter(manager);
        filter.setBearerTokenResolver(new CredentialEndpointBearerResolver());
        var request=new MockHttpServletRequest(method,path);request.addHeader("Authorization","Bearer expired-access");
        request.setCookies(new Cookie("refresh_token","cookie-to-be-verified-by-controller"));
        var chain=new MockFilterChain(); filter.doFilter(request,new MockHttpServletResponse(),chain);
        verifyNoInteractions(manager); assertThat(chain.getRequest()).isSameAs(request);
        assertThat(request.getCookies()[0].getValue()).isEqualTo("cookie-to-be-verified-by-controller");
    }
    @Test void protectedRoutesStillResolveAndAuthenticateBearer(){
        var request=new MockHttpServletRequest("GET","/api/v1/auth/account");request.addHeader("Authorization","Bearer signed-access");
        assertThat(new CredentialEndpointBearerResolver().resolve(request)).isEqualTo("signed-access");
        var change=new MockHttpServletRequest("POST","/api/v1/auth/password/change");change.addHeader("Authorization","Bearer signed-access");
        assertThat(new CredentialEndpointBearerResolver().resolve(change)).isEqualTo("signed-access");
    }
}

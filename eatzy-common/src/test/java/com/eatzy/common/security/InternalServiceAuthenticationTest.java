package com.eatzy.common.security;

import org.junit.jupiter.api.*;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.mock.web.*;
import org.springframework.security.core.context.SecurityContextHolder;
import static org.assertj.core.api.Assertions.*;

class InternalServiceAuthenticationTest {
    private final String secret="synthetic-local-test-key-12345678901234567890";
    @AfterEach void clear() { SecurityContextHolder.clearContext(); }
    @Test void forgedHeaderCannotAuthenticate() throws Exception {
        var filter=new InternalServiceAuthenticationFilter(new MockEnvironment().withProperty("EATZY_ORDER_SERVICE_TOKEN",secret));
        var request=new MockHttpServletRequest();request.addHeader("X-Eatzy-Service","eatzy-order-service");
        request.addHeader("X-Eatzy-Service-Token","wrong");var response=new MockHttpServletResponse();
        filter.doFilter(request,response,new MockFilterChain());assertThat(response.getStatus()).isEqualTo(401);
        assertThat(SecurityContextHolder.getContext().getAuthentication()).isNull();
    }
    @Test void validCredentialHasOnlyTheSpecificServiceRole() throws Exception {
        var filter=new InternalServiceAuthenticationFilter(new MockEnvironment().withProperty("EATZY_ORDER_SERVICE_TOKEN",secret));
        var request=new MockHttpServletRequest();request.addHeader("X-Eatzy-Service","eatzy-order-service");
        request.addHeader("X-Eatzy-Service-Token",secret);filter.doFilter(request,new MockHttpServletResponse(),new MockFilterChain());
        assertThat(SecurityContextHolder.getContext().getAuthentication().getAuthorities()).extracting("authority").containsExactly("ROLE_INTERNAL_ORDER");
    }
    @Test void emptyConfigurationFailsClosed() throws Exception {
        var filter=new InternalServiceAuthenticationFilter(new MockEnvironment());var request=new MockHttpServletRequest();
        request.addHeader("X-Eatzy-Service","eatzy-order-service");request.addHeader("X-Eatzy-Service-Token",secret);
        var response=new MockHttpServletResponse();filter.doFilter(request,response,new MockFilterChain());assertThat(response.getStatus()).isEqualTo(401);
    }
    @Test void refreshAndLegacyTokensCannotBeUsedAsAccessTokens() {
        var validator=new AccessTokenValidator();
        for(String use:java.util.List.of("refresh","legacy")) {
            var token=org.springframework.security.oauth2.jwt.Jwt.withTokenValue("test").header("alg","none").claim("token_use",use).build();
            assertThat(validator.validate(token).hasErrors()).isTrue();
        }
        assertThat(validator.validate(org.springframework.security.oauth2.jwt.Jwt.withTokenValue("test").header("alg","none")
                .claim("token_use","access").build()).hasErrors()).isFalse();
    }
}

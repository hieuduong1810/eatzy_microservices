package com.eatzy.auth.config;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.eatzy.auth.controller.*;
import com.eatzy.auth.domain.User;
import com.eatzy.auth.mapper.UserMapper;
import com.eatzy.auth.repository.*;
import com.eatzy.auth.service.*;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.nimbusds.jose.jwk.RSAKey;

import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.http.converter.HttpMessageConverter;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.oauth2.jwt.*;
import org.springframework.security.web.FilterChainProxy;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.junit.jupiter.web.SpringJUnitWebConfig;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import org.springframework.web.servlet.config.annotation.*;

import java.util.*;

/**
 * Production Auth filter chain and controllers; crypto decoding is mocked, session rules are real.
 */
@SpringJUnitWebConfig({SecurityConfiguration.class, PrivateUserSecurityTest.Web.class})
@TestPropertySource(
        properties = {
            "foodDelivery.jwt.keystore-path=classpath:unused-test-key",
            "foodDelivery.jwt.keystore-password=unused-test-password",
            "foodDelivery.jwt.key-alias=unused-test-alias"
        })
class PrivateUserSecurityTest {
    @Configuration
    @EnableWebSecurity
    @EnableWebMvc
    @Import({
        UserController.class,
        MediaFileController.class,
        PasswordController.class,
        UserMapper.class,
        AuthAccess.class,
        CustomAuthenticationEntryPoint.class,
        com.eatzy.common.config.FormatRestResponse.class,
        com.eatzy.common.exception.GlobalException.class
    })
    static class Web implements WebMvcConfigurer {
        @Bean
        ObjectMapper objectMapper() {
            return new ObjectMapper();
        }

        @Override
        public void configureMessageConverters(List<HttpMessageConverter<?>> converters) {
            converters.add(
                    new org.springframework.http.converter.ByteArrayHttpMessageConverter());
            converters.add(
                    new org.springframework.http.converter.json.MappingJackson2HttpMessageConverter(
                            objectMapper()));
        }
    }

    @Autowired WebApplicationContext context;
    @Autowired FilterChainProxy chain;
    @MockitoBean JwtDecoder jwtDecoder;
    @MockitoBean JwtEncoder jwtEncoder;
    @MockitoBean RSAKey rsaKey;
    @MockitoBean UserRepository userRows;
    @MockitoBean UserService users;
    @MockitoBean DriverProfileRepository drivers;
    @MockitoBean AuthAdmissionService admission;
    @MockitoBean MediaFileService files;
    @MockitoBean PasswordService passwords;
    MockMvc mvc;
    User account;
    final String session = "12345678-1234-1234-1234-123456789012";

    @BeforeEach
    void setup() {
        mvc = MockMvcBuilders.webAppContextSetup(context).addFilters(chain).build();
        var role = new com.eatzy.auth.domain.Role();
        role.setId(7L);
        role.setName("CUSTOMER");
        role.setActive(true);
        account =
                User.builder()
                        .id(1L)
                        .email("private-owner@example.test")
                        .name("Private owner")
                        .phoneNumber("PRIVATE_PHONE")
                        .address("PRIVATE_ADDRESS")
                        .password("PRIVATE_PASSWORD")
                        .refreshToken("PRIVATE_REFRESH")
                        .sessionId(session)
                        .role(role)
                        .isActive(true)
                        .build();
        when(userRows.accountState(account.getEmail()))
                .thenAnswer(
                        inv ->
                                Optional.of(
                                        new com.eatzy.auth.domain.res.auth.AccountState(
                                                account.getId(),
                                                account.getEmail(),
                                                account.getName(),
                                                account.getIsActive(),
                                                account.isAccountBlocked(),
                                                account.getSessionId(),
                                                account.getRole().getId(),
                                                account.getRole().getName(),
                                                account.getRole().isActive())));
        when(users.getUserById(1L)).thenReturn(account);
        when(jwtDecoder.decode("access-fixture")).thenReturn(token("access"));
        when(jwtDecoder.decode("refresh-fixture")).thenReturn(token("refresh"));
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "/users/1",
                "/users/email/private-owner@example.test",
                "/users/role/ADMIN",
                "/users/internal/1",
                "/users/internal/email/private-owner@example.test",
                "/users/internal/role/ADMIN",
                "/addresses/me",
                "/addresses/11",
                "/customer-profile/me",
                "/driver-profiles/33",
                "/driver-profiles/user/1",
                "/driver-profiles/33/kyc-revisions",
                "/driver-kyc-revisions/pending"
            })
    void anonymousLookupHasNoPrivateFieldsAndNeverReachesBusinessLogic(String path)
            throws Exception {
        var response =
                mvc.perform(get("/api/v1" + path))
                        .andExpect(status().isUnauthorized())
                        .andReturn()
                        .getResponse()
                        .getContentAsString();
        assertPrivateFieldsAbsent(response);
        verifyNoInteractions(users, userRows, drivers, admission);
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "/driver-profiles/user/1/status?status=AVAILABLE",
                "/driver-profiles/user/1/increment-completed-trips"
            })
    void anonymousLegacyDriverWritesNeverReachBusinessLogic(String path) throws Exception {
        mvc.perform(put("/api/v1" + path)).andExpect(status().isUnauthorized());
        verifyNoInteractions(users, userRows, drivers, admission);
    }

    @Test
    void refreshTokenCannotReadPrivateContactInformation() throws Exception {
        var response =
                mvc.perform(
                                get("/api/v1/users/1")
                                        .header("Authorization", "Bearer refresh-fixture"))
                        .andExpect(status().isUnauthorized())
                        .andReturn()
                        .getResponse()
                        .getContentAsString();
        assertPrivateFieldsAbsent(response);
        verifyNoInteractions(users, userRows);
    }

    @Test
    void revokedAccessSessionCannotReadPrivateContactInformation() throws Exception {
        account.setSessionId(null);
        var response =
                mvc.perform(get("/api/v1/users/1").header("Authorization", "Bearer access-fixture"))
                        .andExpect(status().isUnauthorized())
                        .andReturn()
                        .getResponse()
                        .getContentAsString();
        assertPrivateFieldsAbsent(response);
        verifyNoInteractions(users);
    }

    @Test
    void validOwnSessionRetainsTheContactDtoAndExcludesCredentials() throws Exception {
        var response =
                mvc.perform(get("/api/v1/users/1").header("Authorization", "Bearer access-fixture"))
                        .andExpect(status().isOk())
                        .andExpect(jsonPath("$.data.id").value(1))
                        .andExpect(jsonPath("$.data.phoneNumber").value("PRIVATE_PHONE"))
                        .andReturn()
                        .getResponse()
                        .getContentAsString();
        assertThat(response).doesNotContain("PRIVATE_PASSWORD", "PRIVATE_REFRESH", session);
    }

    @Test
    void databaseFailureReturns503WithoutLeakingDetailsOrPretendingTheTokenIsInvalid()
            throws Exception {
        doThrow(
                        new org.springframework.dao.DataAccessResourceFailureException(
                                "SYNTHETIC_PRIVATE_DB_DETAIL"))
                .when(userRows)
                .accountState(account.getEmail());
        var response =
                mvc.perform(get("/api/v1/users/1").header("Authorization", "Bearer access-fixture"))
                        .andExpect(status().isServiceUnavailable())
                        .andExpect(jsonPath("$.statusCode").value(503))
                        .andExpect(header().string("Retry-After", "5"))
                        .andExpect(header().doesNotExist("WWW-Authenticate"))
                        .andReturn()
                        .getResponse();
        assertThat(response.getContentAsString()).doesNotContain("SYNTHETIC_PRIVATE_DB_DETAIL");
        verifyNoInteractions(users);
    }

    @Test
    void invalidJwtDoesNotEchoDecoderDetailsInBodyOrChallenge() throws Exception {
        when(jwtDecoder.decode("private-bad-token"))
                .thenThrow(new BadJwtException("SYNTHETIC_PRIVATE_DECODER_DETAIL"));
        var response =
                mvc.perform(
                                get("/api/v1/users/1")
                                        .header("Authorization", "Bearer private-bad-token"))
                        .andExpect(status().isUnauthorized())
                        .andExpect(jsonPath("$.statusCode").value(401))
                        .andExpect(header().string("WWW-Authenticate", "Bearer"))
                        .andReturn()
                        .getResponse();
        assertThat(response.getContentAsString())
                .doesNotContain("SYNTHETIC_PRIVATE_DECODER_DETAIL");
        verifyNoInteractions(users, userRows);
    }

    @Test
    void jwksInfrastructureFailureUsesRetryable503AndDoesNotLeakItsDetails() throws Exception {
        when(jwtDecoder.decode("jwks-unavailable"))
                .thenThrow(new JwtException("SYNTHETIC_PRIVATE_JWKS_DETAIL"));
        var response =
                mvc.perform(
                                get("/api/v1/users/1")
                                        .header("Authorization", "Bearer jwks-unavailable"))
                        .andExpect(status().isServiceUnavailable())
                        .andExpect(jsonPath("$.statusCode").value(503))
                        .andExpect(header().string("Retry-After", "5"))
                        .andExpect(header().doesNotExist("WWW-Authenticate"))
                        .andReturn()
                        .getResponse();
        assertThat(response.getContentAsString()).doesNotContain("SYNTHETIC_PRIVATE_JWKS_DETAIL");
        verifyNoInteractions(users, userRows);
    }

    @Test
    void aPictureIsPublicButSendingOneOrChangingAPasswordTakesASession() throws Exception {
        String id = "12345678-1234-1234-1234-1234567890ab";
        var picture = new com.eatzy.auth.domain.MediaFile();
        picture.setContentType("image/png");
        picture.setContent(new byte[] {1, 2, 3});
        picture.setSizeBytes(3);
        when(files.find(id)).thenReturn(Optional.of(picture));
        mvc.perform(get("/api/v1/files/" + id).header("Accept", "image/avif,image/*,*/*;q=0.8"))
                .andExpect(status().isOk())
                .andExpect(content().contentType("image/png"))
                .andExpect(content().bytes(new byte[] {1, 2, 3}))
                .andExpect(header().string("X-Content-Type-Options", "nosniff"))
                .andExpect(
                        header().string(
                                        "Cache-Control",
                                        org.hamcrest.Matchers.containsString("immutable")));
        mvc.perform(get("/api/v1/files/unknown")).andExpect(status().isNotFound());

        var file = new org.springframework.mock.web.MockMultipartFile("file", new byte[] {1});
        mvc.perform(multipart("/api/v1/files").file(file)).andExpect(status().isUnauthorized());
        verify(files, never()).store(any(), any(), any());
        String change = "{\"currentPassword\":\"old-one\",\"newPassword\":\"a-new-one\"}";
        mvc.perform(
                        post("/api/v1/auth/password/change")
                                .contentType("application/json")
                                .content(change))
                .andExpect(status().isUnauthorized());
        verifyNoInteractions(passwords);

        when(files.store(account.getEmail(), "dishes", new byte[] {1}))
                .thenReturn(
                        new MediaFileService.Stored("https://x.test/1", null));
        mvc.perform(
                        multipart("/api/v1/files")
                                .file(file)
                                .param("folder", "dishes")
                                .header("Authorization", "Bearer access-fixture"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.fileName").value("https://x.test/1"));
        verify(admission).requireIdentity(AuthAdmissionService.Action.UPLOAD, account.getEmail());
        mvc.perform(
                        post("/api/v1/auth/password/change")
                                .contentType("application/json")
                                .content(change)
                                .header("Authorization", "Bearer access-fixture"))
                .andExpect(status().isOk());
        verify(passwords).change(account.getEmail(), "old-one", "a-new-one");
    }

    @Test
    void aForgottenPasswordNeedsNoSessionAndSaysNothingAboutTheAccount() throws Exception {
        mvc.perform(
                        post("/api/v1/auth/password/forgot")
                                .contentType("application/json")
                                .content("{\"email\":\"nobody@example.test\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.resendAfterSeconds").value(60));
        verify(admission).requireGlobal(AuthAdmissionService.Action.FORGOT);
        verify(admission)
                .requireIdentity(AuthAdmissionService.Action.FORGOT, "nobody@example.test");
        verify(passwords).sendCode("nobody@example.test");
        for (String code : new String[] {"12345", "12345a", ""})
            mvc.perform(
                            post("/api/v1/auth/password/check")
                                    .contentType("application/json")
                                    .content(
                                            "{\"email\":\"nobody@example.test\",\"code\":\""
                                                    + code
                                                    + "\"}"))
                    .andExpect(status().isBadRequest());
        verify(passwords, never()).checkCode(any(), any());
    }

    private Jwt token(String purpose) {
        return Jwt.withTokenValue("fixture")
                .header("alg", "RS256")
                .subject(account.getEmail())
                .claim("token_use", purpose)
                .claim("session_id", session)
                .claim("user", Map.of("id", 1L))
                .claim("permission", List.of("ROLE_CUSTOMER"))
                .build();
    }

    private void assertPrivateFieldsAbsent(String response) {
        assertThat(response)
                .doesNotContain(
                        account.getEmail(),
                        "PRIVATE_PHONE",
                        "PRIVATE_ADDRESS",
                        "PRIVATE_PASSWORD",
                        "PRIVATE_REFRESH");
    }
}

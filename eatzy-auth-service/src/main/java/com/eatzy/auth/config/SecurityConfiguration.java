package com.eatzy.auth.config;

import com.eatzy.auth.repository.UserRepository;
import com.eatzy.auth.util.SecurityUtil;
import com.eatzy.common.security.InternalServiceAuthenticationFilter;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.source.ImmutableJWKSet;
import com.nimbusds.jose.jwk.source.JWKSource;
import com.nimbusds.jose.proc.SecurityContext;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;
import org.springframework.core.io.Resource;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.jwt.BadJwtException;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;
import org.springframework.security.oauth2.server.resource.authentication.JwtGrantedAuthoritiesConverter;
import org.springframework.security.oauth2.server.resource.web.authentication.BearerTokenAuthenticationFilter;
import org.springframework.security.web.SecurityFilterChain;

import java.io.InputStream;
import java.security.KeyStore;
import java.security.interfaces.RSAPrivateKey;
import java.security.interfaces.RSAPublicKey;

@Configuration
@EnableMethodSecurity(securedEnabled = true)
public class SecurityConfiguration {

    @Value("${foodDelivery.jwt.keystore-path}")
    private Resource keyStoreResource;

    @Value("${foodDelivery.jwt.keystore-password}")
    private String keyStorePassword;

    @Value("${foodDelivery.jwt.key-alias}")
    private String keyAlias;

    @Bean
    public RSAKey rsaKey() {
        try {
            KeyStore keyStore = KeyStore.getInstance("JKS");
            try (InputStream is = keyStoreResource.getInputStream()) {
                keyStore.load(is, keyStorePassword.toCharArray());
            }
            RSAPrivateKey privateKey =
                    (RSAPrivateKey) keyStore.getKey(keyAlias, keyStorePassword.toCharArray());
            RSAPublicKey publicKey =
                    (RSAPublicKey) keyStore.getCertificate(keyAlias).getPublicKey();

            return signingKey(publicKey, privateKey);
        } catch (Exception e) {
            throw new IllegalStateException("Failed to load RSA Keystore", e);
        }
    }

    static RSAKey signingKey(RSAPublicKey publicKey, RSAPrivateKey privateKey)
            throws com.nimbusds.jose.JOSEException {
        if (publicKey.getModulus().bitLength() < 2048)
            throw new IllegalStateException("RSA signing key must be at least 2048 bits");
        String id = new RSAKey.Builder(publicKey).build().computeThumbprint().toString();
        return new RSAKey.Builder(publicKey).privateKey(privateKey).keyID(id).build();
    }

    @Bean
    public PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }

    @Bean
    public SecurityFilterChain filterChain(
            HttpSecurity http,
            CustomAuthenticationEntryPoint customAuthenticationEntryPoint,
            Environment environment,
            JwtDecoder jwtDecoder,
            UserRepository userRepository,
            com.eatzy.auth.service.AuthAdmissionService admission)
            throws Exception {
        String[] whiteList = {
            "/",
            "/api/v1/auth/login",
            "/api/v1/auth/refresh",
            "/api/v1/auth/register",
            "/api/v1/auth/register/driver",
            "/api/v1/auth/register/restaurant",
            "/api/v1/auth/password/forgot",
            "/api/v1/auth/password/check",
            "/api/v1/auth/password/reset",
            "/api/v1/email/**",
            "/.well-known/jwks.json",
            "/v3/api-docs",
            "/v3/api-docs/**",
            "/swagger-ui/**",
            "/swagger-ui.html"
        };
        http.csrf(csrf -> csrf.disable())
                .cors(cors -> cors.disable())
                .authorizeHttpRequests(
                        authz ->
                                authz.requestMatchers(whiteList)
                                        .permitAll()
                                        .requestMatchers(
                                                org.springframework.http.HttpMethod.GET,
                                                "/api/v1/files/*")
                                        .permitAll()
                                        .requestMatchers("/actuator/health", "/actuator/health/**")
                                        .permitAll()
                                        .requestMatchers("/actuator/**")
                                        .hasRole("ADMIN")
                                        .requestMatchers(
                                                "/api/v1/roles/**", "/api/v1/permissions/**")
                                        .hasAuthority("AREA_ADMINS")
                                        .anyRequest()
                                        .authenticated())
                .addFilterBefore(
                        new AuthDependencyFailureFilter(customAuthenticationEntryPoint),
                        BearerTokenAuthenticationFilter.class)
                .addFilterBefore(
                        new InternalServiceAuthenticationFilter(environment),
                        BearerTokenAuthenticationFilter.class)
                .addFilterBefore(
                        new AnonymousAuthAdmissionFilter(
                                admission,
                                environment.getProperty(
                                        "eatzy.auth.abuse.max-in-flight", Integer.class, 16)),
                        BearerTokenAuthenticationFilter.class)
                .oauth2ResourceServer(
                        oauth2 ->
                                oauth2.bearerTokenResolver(new CredentialEndpointBearerResolver())
                                        .jwt(
                                                jwt ->
                                                        jwt.decoder(
                                                                        token -> {
                                                                            var decoded =
                                                                                    jwtDecoder
                                                                                            .decode(
                                                                                                    token);
                                                                            if (!"access"
                                                                                    .equals(
                                                                                            decoded
                                                                                                    .getClaimAsString(
                                                                                                            "token_use"))) {
                                                                                throw new BadJwtException(
                                                                                        "Access"
                                                                                            + " token"
                                                                                            + " required");
                                                                            }
                                                                            com.eatzy.auth.domain
                                                                                            .res
                                                                                            .auth
                                                                                            .AccountState
                                                                                    user;
                                                                            try {
                                                                                user =
                                                                                        userRepository
                                                                                                .accountState(
                                                                                                        decoded
                                                                                                                .getSubject())
                                                                                                .orElse(
                                                                                                        null);
                                                                            } catch (
                                                                                    org
                                                                                                    .springframework
                                                                                                    .dao
                                                                                                    .DataAccessException
                                                                                            unavailable) {
                                                                                throw new org
                                                                                        .springframework
                                                                                        .security
                                                                                        .authentication
                                                                                        .AuthenticationServiceException(
                                                                                        "Account"
                                                                                            + " verification"
                                                                                            + " unavailable",
                                                                                        unavailable);
                                                                            }
                                                                            com.eatzy.auth.util
                                                                                    .SessionAccessValidator
                                                                                    .validateAccount(
                                                                                            decoded,
                                                                                            user);
                                                                            return withAreas(
                                                                                    decoded, user);
                                                                        })
                                                                .jwtAuthenticationConverter(
                                                                        jwtAuthenticationConverter()))
                                        .authenticationEntryPoint(customAuthenticationEntryPoint)
                                        .accessDeniedHandler(customAuthenticationEntryPoint))
                .exceptionHandling(
                        errors ->
                                errors.authenticationEntryPoint(customAuthenticationEntryPoint)
                                        .accessDeniedHandler(customAuthenticationEntryPoint))
                .formLogin(f -> f.disable())
                .sessionManagement(
                        session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS));
        return http.build();
    }

    private static final String AREAS = "admin_areas";

    /** What an administrator looks after comes from the account and never from the token. */
    private static org.springframework.security.oauth2.jwt.Jwt withAreas(
            org.springframework.security.oauth2.jwt.Jwt token,
            com.eatzy.auth.domain.res.auth.AccountState account) {
        var areas =
                com.eatzy.auth.util.AdminAreas.of(account.roleName(), account.adminAreas()).stream()
                        .map(com.eatzy.common.security.AdminArea::authority)
                        .toList();
        return org.springframework.security.oauth2.jwt.Jwt.withTokenValue(token.getTokenValue())
                .headers(headers -> headers.putAll(token.getHeaders()))
                .claims(
                        claims -> {
                            claims.putAll(token.getClaims());
                            claims.put(AREAS, areas);
                        })
                .build();
    }

    @Bean
    public JwtAuthenticationConverter jwtAuthenticationConverter() {
        JwtGrantedAuthoritiesConverter grantedAuthoritiesConverter =
                new JwtGrantedAuthoritiesConverter();
        grantedAuthoritiesConverter.setAuthorityPrefix("");
        grantedAuthoritiesConverter.setAuthoritiesClaimName("permission");

        JwtAuthenticationConverter jwtAuthenticationConverter = new JwtAuthenticationConverter();
        jwtAuthenticationConverter.setJwtGrantedAuthoritiesConverter(
                token -> {
                    var authorities =
                            new java.util.ArrayList<org.springframework.security.core.GrantedAuthority>(
                                    grantedAuthoritiesConverter.convert(token));
                    var areas = token.getClaimAsStringList(AREAS);
                    if (areas != null)
                        for (String area : areas)
                            authorities.add(
                                    new org.springframework.security.core.authority
                                            .SimpleGrantedAuthority(area));
                    return authorities;
                });
        return jwtAuthenticationConverter;
    }

    @Bean
    public JwtEncoder jwtEncoder(RSAKey rsaKey) {
        JWKSource<SecurityContext> jwkSource = new ImmutableJWKSet<>(new JWKSet(rsaKey));
        return new NimbusJwtEncoder(jwkSource);
    }

    @Bean
    public JwtDecoder jwtDecoder(RSAKey rsaKey) {
        try {
            NimbusJwtDecoder jwtDecoder =
                    NimbusJwtDecoder.withPublicKey(rsaKey.toRSAPublicKey())
                            .signatureAlgorithm(SecurityUtil.JWT_ALGORITHM)
                            .build();
            return token -> {
                try {
                    return jwtDecoder.decode(token);
                } catch (Exception e) {
                    System.out.println(">>>JWT error: " + e.getMessage());
                    throw e;
                }
            };
        } catch (com.nimbusds.jose.JOSEException e) {
            throw new RuntimeException("Failed to get RSA public key", e);
        }
    }
}

package com.eatzy.auth.util;

import com.eatzy.auth.domain.res.ResLoginDTO;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm;
import org.springframework.security.oauth2.jwt.BadJwtException;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

@Service
public class SecurityUtil {

    private final JwtEncoder jwtEncoder;
    private final JwtDecoder jwtDecoder;

    public SecurityUtil(JwtEncoder jwtEncoder, JwtDecoder jwtDecoder) {
        this.jwtEncoder = jwtEncoder;
        this.jwtDecoder = jwtDecoder;
    }

    public static final SignatureAlgorithm JWT_ALGORITHM = SignatureAlgorithm.RS256;

    @Value("${foodDelivery.jwt.access-token-validity-in-seconds}")
    private long accessTokenExpiration;

    @Value("${foodDelivery.jwt.refresh-token-validity-in-seconds}")
    private long refreshTokenExpiration;

    public String createAccessToken(String email, ResLoginDTO dto, String sessionId) {
        if (sessionId == null || sessionId.length() != 36)
            throw new IllegalArgumentException("Active session required");
        ResLoginDTO.UserInsideToken userInsideToken = dto.new UserInsideToken();
        userInsideToken.setId(dto.getUser().getId());
        userInsideToken.setEmail(dto.getUser().getEmail());
        userInsideToken.setName(dto.getUser().getName());

        Instant now = Instant.now();
        Instant validity = now.plus(this.accessTokenExpiration, ChronoUnit.SECONDS);

        List<String> listAuthority = authorities(dto.getUser().getRole());

        JwtClaimsSet claims =
                JwtClaimsSet.builder()
                        .issuedAt(now)
                        .expiresAt(validity)
                        .subject(email)
                        .claim("token_use", "access")
                        .claim("session_id", sessionId)
                        .claim("user", userInsideToken)
                        .claim("permission", listAuthority)
                        .build();

        JwsHeader jwsHeader = JwsHeader.with(JWT_ALGORITHM).build();
        return this.jwtEncoder.encode(JwtEncoderParameters.from(jwsHeader, claims)).getTokenValue();
    }

    public String createRefreshToken(String email, ResLoginDTO dto) {
        ResLoginDTO.UserInsideToken userInsideToken = dto.new UserInsideToken();
        userInsideToken.setId(dto.getUser().getId());
        userInsideToken.setEmail(dto.getUser().getEmail());
        userInsideToken.setName(dto.getUser().getName());

        Instant now = Instant.now();
        Instant validity = now.plus(this.refreshTokenExpiration, ChronoUnit.SECONDS);

        JwtClaimsSet claims =
                JwtClaimsSet.builder()
                        .id(UUID.randomUUID().toString())
                        .issuedAt(now)
                        .expiresAt(validity)
                        .subject(email)
                        .claim("token_use", "refresh")
                        .claim("user", userInsideToken)
                        .build();

        JwsHeader jwsHeader = JwsHeader.with(JWT_ALGORITHM).build();
        return this.jwtEncoder.encode(JwtEncoderParameters.from(jwsHeader, claims)).getTokenValue();
    }

    public Jwt checkValidRefreshToken(String token) {
        try {
            Jwt jwt = jwtDecoder.decode(token);
            if (!"refresh".equals(jwt.getClaimAsString("token_use"))) {
                throw new BadJwtException("Refresh token required");
            }
            return jwt;
        } catch (Exception e) {
            System.out.println(">>> Refresh Token error: " + e.getMessage());
            throw e;
        }
    }

    public static List<String> authorities(com.eatzy.auth.domain.Role role) {
        return role == null ? List.of() : authorities(role.getName(), role.isActive());
    }

    public static List<String> authorities(String roleName, boolean active) {
        if (!active || roleName == null) return List.of();
        String name = roleName.trim().toUpperCase(Locale.ROOT).replace('-', '_').replace(' ', '_');
        if (name.startsWith("ROLE_")) name = name.substring(5);
        // Internal service authorities are never minted from a user-editable role record.
        return switch (name) {
            case "ADMIN", "RESTAURANT", "DRIVER", "CUSTOMER" -> List.of("ROLE_" + name);
            default -> List.of();
        };
    }
}

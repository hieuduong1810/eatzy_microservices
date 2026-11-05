package com.eatzy.auth.util;

import com.eatzy.auth.domain.res.ResLoginDTO;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.source.ImmutableJWKSet;
import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;
import org.springframework.test.util.ReflectionTestUtils;

import java.security.KeyPairGenerator;
import java.security.interfaces.RSAPrivateKey;
import java.security.interfaces.RSAPublicKey;
import java.util.HashSet;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class SecurityUtilTest {
    @Test void accessTokenCarriesServerSessionAndCannotBeMintedWithoutOne() throws Exception {
        var generator=KeyPairGenerator.getInstance("RSA"); generator.initialize(2048); var pair=generator.generateKeyPair();
        var key=new RSAKey.Builder((RSAPublicKey)pair.getPublic()).privateKey((RSAPrivateKey)pair.getPrivate()).keyID("session-test").build();
        var encoder=new NimbusJwtEncoder(new ImmutableJWKSet<>(new JWKSet(key)));
        var decoder=NimbusJwtDecoder.withPublicKey((RSAPublicKey)pair.getPublic()).signatureAlgorithm(SecurityUtil.JWT_ALGORITHM).build();
        var security=new SecurityUtil(encoder,decoder); ReflectionTestUtils.setField(security,"accessTokenExpiration",900L);
        var dto=new ResLoginDTO(); var role=new com.eatzy.auth.domain.Role(); role.setName("CUSTOMER"); role.setActive(true);
        dto.setUser(dto.new UserLogin(1L,"session@invalid.test","Synthetic",role));
        String session=UUID.randomUUID().toString(); var token=decoder.decode(security.createAccessToken("session@invalid.test",dto,session));
        assertThat(token.getClaimAsString("session_id")).isEqualTo(session);
        assertThat(token.getClaimAsStringList("permission")).containsExactly("ROLE_CUSTOMER");
        org.assertj.core.api.Assertions.assertThatThrownBy(()->security.createAccessToken("session@invalid.test",dto,null)).isInstanceOf(IllegalArgumentException.class);
    }
    @Test
    void everyRefreshHasUniqueSignedJtiEvenWithSameUserAndValidity() throws Exception {
        var generator = KeyPairGenerator.getInstance("RSA");
        generator.initialize(2048);
        var pair = generator.generateKeyPair();
        var key = new RSAKey.Builder((RSAPublicKey) pair.getPublic())
                .privateKey((RSAPrivateKey) pair.getPrivate()).keyID("audit-test-only").build();
        var encoder = new NimbusJwtEncoder(new ImmutableJWKSet<>(new JWKSet(key)));
        var decoder = NimbusJwtDecoder.withPublicKey((RSAPublicKey) pair.getPublic())
                .signatureAlgorithm(SecurityUtil.JWT_ALGORITHM).build();
        var security = new SecurityUtil(encoder, decoder);
        ReflectionTestUtils.setField(security, "refreshTokenExpiration", 3600L);
        ResLoginDTO dto = new ResLoginDTO();
        dto.setUser(dto.new UserLogin(1L, "audit@example.test", "Audit", null));

        var tokens = new HashSet<String>();
        var ids = new HashSet<UUID>();
        for (int i = 0; i < 4; i++) {
            String token = security.createRefreshToken("audit@example.test", dto);
            var decoded = security.checkValidRefreshToken(token);
            assertThat(decoded.getSubject()).isEqualTo("audit@example.test");
            assertThat(decoded.getId()).isNotBlank();
            assertThat(tokens.add(token)).isTrue();
            assertThat(ids.add(UUID.fromString(decoded.getId()))).isTrue();
        }
    }
}

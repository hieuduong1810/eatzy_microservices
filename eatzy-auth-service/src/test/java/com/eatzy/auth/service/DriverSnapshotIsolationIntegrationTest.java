package com.eatzy.auth.service;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

import com.eatzy.auth.domain.*;
import com.eatzy.auth.domain.Role;
import com.eatzy.auth.repository.*;
import com.eatzy.common.exception.IdInvalidException;
import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.*;
import javax.sql.DataSource;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.*;
import org.springframework.context.annotation.*;
import org.springframework.jdbc.datasource.DelegatingDataSource;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.context.junit.jupiter.SpringJUnitConfig;
import org.springframework.transaction.*;
import org.springframework.transaction.support.*;

/** Reproduce modern MariaDB's snapshot checks without changing the owner's database/server. */
@EnabledIfEnvironmentVariable(named = "EATZY_AUDIT_MARIADB", matches = "true")
@SpringJUnitConfig({
    RefreshTokenIntegrationTest.TestConfiguration.class,
    ProfileOwnershipIntegrationTest.Extra.class,
    DriverSnapshotIsolationIntegrationTest.SnapshotConfiguration.class
})
class DriverSnapshotIsolationIntegrationTest {
    @Configuration
    static class SnapshotConfiguration {
        @Bean
        @Primary
        DataSource snapshotDataSource(@Qualifier("dataSource") DataSource source) {
            return new DelegatingDataSource(source) {
                @Override
                public Connection getConnection() throws SQLException {
                    Connection connection = super.getConnection();
                    try {
                        if (!connection.getMetaData().getURL().startsWith("jdbc:mariadb://127.0.0.1:13317/eatzy_audit"))
                            throw new SQLException("Snapshot fixture must use the disposable audit database");
                        try (var statement = connection.createStatement()) {
                            statement.execute("SET SESSION innodb_snapshot_isolation=ON");
                        }
                        return connection;
                    } catch (SQLException failure) {
                        connection.close();
                        throw failure;
                    }
                }
            };
        }
    }

    @Autowired UserRepository users;
    @Autowired RoleRepository roles;
    @Autowired DriverProfileRepository profiles;
    @Autowired DriverGeoProjectionRepository geoRows;
    @Autowired DriverProfileService service;
    @Autowired PlatformTransactionManager manager;
    @MockitoSpyBean UserService accounts;
    User user;
    Role role;
    DriverProfile profile;

    @BeforeEach
    void setup() {
        role = new Role();
        role.setName("DRIVER");
        role.setActive(true);
        role = roles.saveAndFlush(role);
        user = users.saveAndFlush(User.builder().email(UUID.randomUUID()+"@example.test")
                .password("synthetic").role(role).isActive(true).build());
        profile = profiles.saveAndFlush(DriverKycTestData.approved(DriverProfile.builder()
                .user(user).status("AVAILABLE").completedTrips(0).codLimit(BigDecimal.ZERO)
                .currentLatitude(new BigDecimal("10.5")).currentLongitude(new BigDecimal("106.5")).build()));
        var jwt = Jwt.withTokenValue("synthetic").header("alg","none").subject(user.getEmail())
                .claim("user",Map.of("id",user.getId())).build();
        SecurityContextHolder.getContext().setAuthentication(new JwtAuthenticationToken(jwt,
                List.of(new SimpleGrantedAuthority("ROLE_DRIVER"))));
    }

    @AfterEach
    void cleanup() {
        reset(accounts);
        SecurityContextHolder.clearContext();
        geoRows.deleteById(user.getId());
        profiles.deleteById(profile.getId());
        users.deleteById(user.getId());
        roles.deleteById(role.getId());
    }

    /** Commit GPS after the command has already read its user's old profile snapshot. */
    void concurrentGpsAfterUserRead() {
        doAnswer(invocation -> {
            User loaded = (User) invocation.callRealMethod();
            var update = new TransactionTemplate(manager);
            update.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
            update.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
            update.executeWithoutResult(status -> {
                var current = profiles.findById(profile.getId()).orElseThrow();
                current.setCurrentLatitude(new BigDecimal("10.6"));
                profiles.saveAndFlush(current);
            });
            return loaded;
        }).when(accounts).handleGetUserByUsername(user.getEmail());
    }

    @Test
    void offlineAfterConcurrentGpsKeepsLatestCoordinatesAndPublishesOnlyOfflineIntent() throws Exception {
        concurrentGpsAfterUserRead();
        assertThat(service.goOffline().getStatus()).isEqualTo("OFFLINE");
        var stored = profiles.findById(profile.getId()).orElseThrow();
        assertThat(stored.getCurrentLatitude()).isEqualByComparingTo("10.6");
        assertThat(stored.getStatus()).isEqualTo("OFFLINE");
        assertThat(geoRows.findById(user.getId()).orElseThrow().isOnline()).isFalse();
    }

    @Test
    void onlineAfterConcurrentGpsUsesCommittedCoordinates() throws Exception {
        concurrentGpsAfterUserRead();
        assertThat(service.goOnline().getStatus()).isEqualTo("AVAILABLE");
        assertThat(profiles.findById(profile.getId()).orElseThrow().getCurrentLatitude())
                .isEqualByComparingTo("10.6");
        assertThat(geoRows.findById(user.getId()).orElseThrow().isOnline()).isTrue();
    }

    @Test
    void heldOrderStillPreventsOfflineAndDoesNotStageAnOfflineProjection() {
        new TransactionTemplate(manager).executeWithoutResult(status -> {
            var current = profiles.findById(profile.getId()).orElseThrow();
            current.setStatus("UNAVAILABLE");
            current.setReservedOrderId(77L);
            profiles.saveAndFlush(current);
        });
        concurrentGpsAfterUserRead();
        assertThatThrownBy(() -> service.goOffline()).isInstanceOf(IdInvalidException.class)
                .hasMessage("Driver has an active order reservation");
        var stored = profiles.findById(profile.getId()).orElseThrow();
        assertThat(stored.getReservedOrderId()).isEqualTo(77L);
        assertThat(stored.getStatus()).isEqualTo("UNAVAILABLE");
        assertThat(stored.getCurrentLatitude()).isEqualByComparingTo("10.6");
        assertThat(geoRows.findById(user.getId())).isEmpty();
    }

    @Test
    void gpsCommandKeepsProjectionAtomicWithSnapshotChecksEnabled() throws Exception {
        service.updateDriverLocation(user.getId(),new BigDecimal("10.7"),new BigDecimal("106.7"));
        assertThat(profiles.findById(profile.getId()).orElseThrow().getCurrentLatitude())
                .isEqualByComparingTo("10.7");
        assertThat(geoRows.findById(user.getId()).orElseThrow().isOnline()).isTrue();
    }
}

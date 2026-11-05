package com.eatzy.auth.service;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

import com.eatzy.auth.domain.*;
import com.eatzy.auth.mapper.*;
import com.eatzy.auth.repository.*;
import com.eatzy.common.exception.IdInvalidException;

import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.test.context.junit.jupiter.SpringJUnitConfig;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.*;
import java.util.concurrent.*;

/** Real committed transactions; EATZY_AUDIT_MARIADB switches the fixture from H2 to MariaDB. */
@SpringJUnitConfig({
    RefreshTokenIntegrationTest.TestConfiguration.class,
    ProfileOwnershipIntegrationTest.Extra.class
})
class ProfileOwnershipIntegrationTest {
    @Configuration
    @Import({
        AddressService.class,
        AddressMapper.class,
        DriverProfileService.class,
        DriverKycRevisionService.class,
        DriverGeoProjectionService.class,
        DriverGeoDeletionListener.class,
        DriverProfileMapper.class,
        DriverReservationService.class
    })
    static class Extra {
        @Bean
        com.eatzy.common.service.RedisGeoService geo() {
            return mock(com.eatzy.common.service.RedisGeoService.class);
        }

        @Bean
        com.eatzy.auth.kafka.AuthMessagePublisher publisher() {
            return mock(com.eatzy.auth.kafka.AuthMessagePublisher.class);
        }
    }

    @Autowired AddressService addresses;
    @Autowired AddressRepository addressRows;
    @Autowired UserRepository users;
    @Autowired RoleRepository roles;
    @Autowired DriverProfileRepository driverRows;
    @Autowired DriverReservationRepository reservations;
    @Autowired DriverCompletedTripRepository trips;
    @Autowired DriverProfileService drivers;
    @Autowired DriverKycRevisionRepository kycRows;
    @Autowired DriverReservationService allocation;
    @Autowired PlatformTransactionManager manager;
    User alice, bob;
    Address address;

    @BeforeEach
    void setup() {
        SecurityContextHolder.clearContext();
        trips.deleteAll();
        reservations.deleteAll();
        driverRows.deleteAll();
        addressRows.deleteAll();
        users.deleteAll();
        roles.deleteAll();
        alice =
                users.saveAndFlush(
                        User.builder()
                                .email("alice@example.test")
                                .password("test-only")
                                .isActive(true)
                                .name("Alice")
                                .build());
        bob =
                users.saveAndFlush(
                        User.builder()
                                .email("bob@example.test")
                                .password("test-only")
                                .isActive(true)
                                .name("Bob")
                                .build());
        address =
                addressRows.saveAndFlush(
                        Address.builder()
                                .customer(alice)
                                .addressLine("Original")
                                .label("Home")
                                .build());
        as(alice, "CUSTOMER");
    }

    @AfterEach
    void clear() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void otherUsersAndOrphanAddressesCannotBeReadUpdatedOrDeleted() {
        as(bob, "CUSTOMER");
        assertThatThrownBy(() -> addresses.getCurrentUserAddressById(address.getId()))
                .isInstanceOf(IdInvalidException.class);
        assertThatThrownBy(
                        () ->
                                addresses.updateCurrentUserAddress(
                                        address.getId(), Address.builder().label("Stolen").build()))
                .isInstanceOf(IdInvalidException.class);
        assertThatThrownBy(() -> addresses.deleteCurrentUserAddress(address.getId()))
                .isInstanceOf(IdInvalidException.class);
        assertThat(addressRows.findById(address.getId()).orElseThrow().getLabel())
                .isEqualTo("Home");
        var orphan = addressRows.saveAndFlush(Address.builder().addressLine("No owner").build());
        assertThatThrownBy(() -> addresses.getCurrentUserAddressById(orphan.getId()))
                .isInstanceOf(IdInvalidException.class);
    }

    @Test
    void selfCreateAndUpdateCannotInjectAnIdOrAnotherOwner() throws Exception {
        assertThatThrownBy(
                        () ->
                                addresses.createCurrentUserAddress(
                                        Address.builder()
                                                .id(address.getId())
                                                .customer(bob)
                                                .build()))
                .isInstanceOf(IdInvalidException.class);
        var created =
                addresses.createCurrentUserAddress(
                        Address.builder().customer(bob).addressLine("New").build());
        assertThat(created.getCustomer().getId()).isEqualTo(alice.getId());
        var updated =
                addresses.updateCurrentUserAddress(
                        address.getId(),
                        Address.builder().id(created.getId()).customer(bob).label("Work").build());
        assertThat(updated.getId()).isEqualTo(address.getId());
        assertThat(updated.getCustomer().getId()).isEqualTo(alice.getId());
        assertThat(addressRows.findById(created.getId()).orElseThrow().getAddressLine())
                .isEqualTo("New");
    }

    @Test
    void addressMutationRollsBackWithTheCallingTransaction() {
        new TransactionTemplate(manager)
                .executeWithoutResult(
                        status -> {
                            try {
                                addresses.updateCurrentUserAddress(
                                        address.getId(),
                                        Address.builder().label("Rollback").build());
                            } catch (IdInvalidException ex) {
                                throw new IllegalStateException(ex);
                            }
                            status.setRollbackOnly();
                        });
        assertThat(addressRows.findById(address.getId()).orElseThrow().getLabel())
                .isEqualTo("Home");
    }

    @Test
    void invalidAdminOwnerTransferRollsBackEarlierFieldChanges() {
        var request =
                Address.builder()
                        .id(address.getId())
                        .addressLine("Must roll back")
                        .customer(User.builder().id(999999L).build())
                        .build();
        assertThatThrownBy(() -> addresses.updateAddress(request))
                .isInstanceOf(IdInvalidException.class);
        var retained = addressRows.findById(address.getId()).orElseThrow();
        assertThat(retained.getAddressLine()).isEqualTo("Original");
        assertThat(retained.getCustomer().getId()).isEqualTo(alice.getId());
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void committedOwnerTransferCannotBeOverwrittenByAnOldOwner(boolean delete) throws Exception {
        var locked = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        var started = new CountDownLatch(1);
        var executor = Executors.newFixedThreadPool(2);
        try {
            var admin =
                    executor.submit(
                            () ->
                                    new TransactionTemplate(manager)
                                            .execute(
                                                    status -> {
                                                        Address row =
                                                                addressRows
                                                                        .findLockedById(
                                                                                address.getId())
                                                                        .orElseThrow();
                                                        row.setCustomer(
                                                                users.findById(bob.getId())
                                                                        .orElseThrow());
                                                        addressRows.saveAndFlush(row);
                                                        locked.countDown();
                                                        await(release);
                                                        return true;
                                                    }));
            assertThat(locked.await(10, TimeUnit.SECONDS)).isTrue();
            var previousOwner =
                    executor.submit(
                            () -> {
                                as(alice, "CUSTOMER");
                                started.countDown();
                                try {
                                    if (delete) addresses.deleteCurrentUserAddress(address.getId());
                                    else
                                        addresses.updateCurrentUserAddress(
                                                address.getId(),
                                                Address.builder().label("Unauthorized").build());
                                    return false;
                                } catch (IdInvalidException
                                        | org.springframework.dao.ConcurrencyFailureException ex) {
                                    return true;
                                } finally {
                                    SecurityContextHolder.clearContext();
                                }
                            });
            assertThat(started.await(10, TimeUnit.SECONDS)).isTrue();
            assertThatThrownBy(() -> previousOwner.get(250, TimeUnit.MILLISECONDS))
                    .isInstanceOf(TimeoutException.class);
            release.countDown();
            assertThat(admin.get(10, TimeUnit.SECONDS)).isTrue();
            assertThat(previousOwner.get(10, TimeUnit.SECONDS)).isTrue();
            var retained = addressRows.findById(address.getId()).orElseThrow();
            assertThat(retained.getCustomer().getId()).isEqualTo(bob.getId());
            assertThat(retained.getLabel()).isEqualTo("Home");
        } finally {
            release.countDown();
            executor.shutdownNow();
        }
    }

    @Test
    void profileEditWaitsForReservationAndRetainsItsState() throws Exception {
        DriverProfile profile = driver();
        var locked = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        var started = new CountDownLatch(1);
        var executor = Executors.newFixedThreadPool(2);
        try {
            var reserve =
                    executor.submit(
                            () ->
                                    new TransactionTemplate(manager)
                                            .execute(
                                                    status -> {
                                                        boolean accepted =
                                                                allocation.reserve(
                                                                        alice.getId(), 91L);
                                                        locked.countDown();
                                                        await(release);
                                                        return accepted;
                                                    }));
            assertThat(locked.await(10, TimeUnit.SECONDS)).isTrue();
            var edit =
                    executor.submit(
                            () -> {
                                as(alice, "DRIVER");
                                started.countDown();
                                try {
                                    return drivers.updateDriverProfile(
                                            DriverProfile.builder()
                                                    .id(profile.getId())
                                                    .vehicleDetails("Updated")
                                                    .build());
                                } finally {
                                    SecurityContextHolder.clearContext();
                                }
                            });
            assertThat(started.await(10, TimeUnit.SECONDS)).isTrue();
            assertThatThrownBy(() -> edit.get(250, TimeUnit.MILLISECONDS))
                    .isInstanceOf(TimeoutException.class);
            release.countDown();
            assertThat(reserve.get(10, TimeUnit.SECONDS)).isTrue();
            edit.get(10, TimeUnit.SECONDS);
            var retained = driverRows.findById(profile.getId()).orElseThrow();
            assertThat(retained.getVehicleDetails()).isEqualTo("Synthetic approved vehicle");
            assertThat(DriverKycDocuments.decode(kycRows.findById(retained.getPendingKycRevisionId()).orElseThrow().getDocuments(),1).path("vehicleDetails").asText()).isEqualTo("Updated");
            assertThat(retained.getReservedOrderId()).isEqualTo(91L);
            assertThat(retained.getStatus()).isEqualTo("UNAVAILABLE");
        } finally {
            release.countDown();
            executor.shutdownNow();
        }
    }

    @Test
    void lockingRefreshReplacesAnAlreadyCachedProfileSnapshot() throws Exception {
        DriverProfile profile = driver();
        as(alice, "DRIVER");
        var executor = Executors.newSingleThreadExecutor();
        try {
            new TransactionTemplate(manager)
                    .executeWithoutResult(
                            status -> {
                                assertThat(
                                                driverRows
                                                        .findById(profile.getId())
                                                        .orElseThrow()
                                                        .getReservedOrderId())
                                        .isNull();
                                try {
                                    assertThat(
                                                    executor.submit(
                                                                    () ->
                                                                            allocation.reserve(
                                                                                    alice.getId(),
                                                                                    92L))
                                                            .get(10, TimeUnit.SECONDS))
                                            .isTrue();
                                    drivers.updateDriverProfile(
                                            DriverProfile.builder()
                                                    .id(profile.getId())
                                                    .vehicleDetails("After stale read")
                                                    .build());
                                } catch (Exception ex) {
                                    throw new IllegalStateException(ex);
                                }
                            });
        } finally {
            executor.shutdownNow();
        }
        var retained = driverRows.findById(profile.getId()).orElseThrow();
        assertThat(retained.getReservedOrderId()).isEqualTo(92L);
        assertThat(retained.getStatus()).isEqualTo("UNAVAILABLE");
        assertThat(retained.getVehicleDetails()).isEqualTo("Synthetic approved vehicle");
        assertThat(DriverKycDocuments.decode(kycRows.findById(retained.getPendingKycRevisionId()).orElseThrow().getDocuments(),1).path("vehicleDetails").asText()).isEqualTo("After stale read");
    }

    private DriverProfile driver() {
        var role = new Role();
        role.setName("DRIVER");
        role.setActive(true);
        role = roles.saveAndFlush(role);
        alice.setRole(role);
        alice = users.saveAndFlush(alice);
        return driverRows.saveAndFlush(
                DriverKycTestData.approved(DriverProfile.builder().user(alice).status("AVAILABLE").completedTrips(0).build()));
    }

    private static void as(User user, String role) {
        var jwt =
                Jwt.withTokenValue("fixture-only")
                        .header("alg", "RS256")
                        .subject(user.getEmail())
                        .claim("user", Map.of("id", user.getId()))
                        .build();
        SecurityContextHolder.getContext()
                .setAuthentication(
                        new JwtAuthenticationToken(
                                jwt, List.of(new SimpleGrantedAuthority("ROLE_" + role))));
    }

    private static void await(CountDownLatch latch) {
        try {
            if (!latch.await(10, TimeUnit.SECONDS))
                throw new IllegalStateException("Fixture lock timed out");
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(ex);
        }
    }
}

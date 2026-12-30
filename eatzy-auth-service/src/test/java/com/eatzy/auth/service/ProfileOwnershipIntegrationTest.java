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
        CustomerProfileService.class,
        CustomerProfileMapper.class,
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

    @Autowired CustomerProfileService customers;
    @Autowired CustomerProfileRepository customerRows;
    @Autowired AddressService addresses;
    @Autowired AddressRepository addressRows;
    @Autowired UserRepository users;
    @Autowired RoleRepository roles;
    @Autowired DriverProfileRepository driverRows;
    @Autowired DriverReservationRepository reservations;
    @Autowired DriverCompletedTripRepository trips;
    @Autowired DriverProfileService drivers;
    @Autowired UserService userService;
    @Autowired DriverKycRevisionRepository kycRows;
    @Autowired DriverReservationService allocation;
    @Autowired PlatformTransactionManager manager;
    @Autowired javax.sql.DataSource ratingDataSource;
    User alice, bob;
    Address address;

    @BeforeEach
    void setup() {
        SecurityContextHolder.clearContext();
        trips.deleteAll();
        reservations.deleteAll();
        driverRows.deleteAll();
        addressRows.deleteAll();
        customerRows.deleteAll();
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
    void anApplicationSetsTheDriversOwnDetailsAndStillWaitsForApproval() throws Exception {
        as(alice, "DRIVER");
        var application = new DriverProfile();
        application.setUser(
                User.builder()
                        .id(alice.getId())
                        .name("Nguyen Van Alice")
                        .phoneNumber("0900000001")
                        .age(25)
                        .password("must-not-be-taken-over")
                        .isActive(false)
                        .build());
        application.setNationalIdNumber("012345678901");
        application.setNationalIdStatus(com.eatzy.common.constant.StatusEnum.APPROVED);
        application.setCodLimit(new java.math.BigDecimal("9000000"));
        var created = drivers.createDriverProfile(application);
        var user = users.findById(alice.getId()).orElseThrow();
        assertThat(user.getName()).isEqualTo("Nguyen Van Alice");
        assertThat(user.getPhoneNumber()).isEqualTo("0900000001");
        assertThat(user.getAge()).isEqualTo(25);
        assertThat(user.getPassword()).isEqualTo("test-only");
        assertThat(user.getIsActive()).isTrue();
        assertThat(created.getNationalIdStatus())
                .isEqualTo(com.eatzy.common.constant.StatusEnum.PENDING);
        assertThat(created.getCodLimit()).isZero();
        assertThat(created.isKycEligible()).isFalse();

        var forBob = new DriverProfile();
        forBob.setUser(User.builder().id(bob.getId()).name("Taken over").build());
        assertThatThrownBy(() -> drivers.createDriverProfile(forBob))
                .isInstanceOf(org.springframework.security.access.AccessDeniedException.class);
        assertThat(users.findById(bob.getId()).orElseThrow().getName()).isEqualTo("Bob");
    }

    @Test
    void aNewPictureForARejectedDocumentGoesBackToTheQueue() throws Exception {
        as(alice, "DRIVER");
        var application = new DriverProfile();
        application.setUser(User.builder().id(alice.getId()).build());
        application.setNationalIdFront("https://x.test/blurred");
        application.setProfilePhoto("https://x.test/me");
        long id = drivers.createDriverProfile(application).getId();

        as(bob, "ADMIN");
        var review = new DriverProfile();
        review.setId(id);
        review.setNationalIdStatus(com.eatzy.common.constant.StatusEnum.REJECTED);
        review.setNationalIdRejectionReason("Not readable");
        review.setProfilePhotoStatus(com.eatzy.common.constant.StatusEnum.APPROVED);
        drivers.updateDriverProfile(review);

        as(alice, "DRIVER");
        var again = new DriverProfile();
        again.setId(id);
        again.setNationalIdFront("https://x.test/sharp");
        var saved = drivers.updateDriverProfile(again);
        assertThat(saved.getNationalIdStatus())
                .isEqualTo(com.eatzy.common.constant.StatusEnum.PENDING);
        assertThat(saved.getNationalIdRejectionReason()).isNull();
        assertThat(saved.getProfilePhotoStatus())
                .isEqualTo(com.eatzy.common.constant.StatusEnum.APPROVED);
    }

    @Test
    void aCustomerSetsAndRemovesTheProfilePicture() throws Exception {
        as(alice, "CUSTOMER");
        var picture = User.builder().avatar("https://x.test/api/v1/files/1").build();
        assertThat(userService.updateCurrentPersonalDetails(picture).getAvatar())
                .isEqualTo("https://x.test/api/v1/files/1");
        assertThat(userService.updateCurrentPersonalDetails(User.builder().name("Alice").build()).getAvatar())
                .isEqualTo("https://x.test/api/v1/files/1");
        assertThat(userService.updateCurrentPersonalDetails(User.builder().avatar("").build()).getAvatar())
                .isNull();
        assertThatThrownBy(
                        () ->
                                userService.updateCurrentPersonalDetails(
                                        User.builder().avatar("javascript:alert(1)").build()))
                .isInstanceOf(IdInvalidException.class);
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
    void firstCustomerProfileSaveAndLaterEditCannotChangeIdentityOrCredentials() throws Exception {
        as(alice, "CUSTOMER");
        var injected = User.builder().id(bob.getId()).email(bob.getEmail()).password("injected")
                .isActive(false).sessionId("injected").refreshToken("injected")
                .role(new Role()).name("Alice edited").phoneNumber("0900000048").build();
        injected.getRole().setId(999L);
        var saved = customers.createCurrentUserProfile(CustomerProfile.builder().user(injected)
                .dateOfBirth(java.time.LocalDate.of(2000, 11, 3)).hometown("Demo").build());
        assertThat(saved.getUser().getId()).isEqualTo(alice.getId());
        assertThat(saved.getDateOfBirth()).isEqualTo(java.time.LocalDate.of(2000, 11, 3));
        var current = users.findById(alice.getId()).orElseThrow();
        assertThat(current.getName()).isEqualTo("Alice edited");
        assertThat(current.getEmail()).isEqualTo(alice.getEmail());
        assertThat(current.getPassword()).isEqualTo("test-only");
        assertThat(current.getIsActive()).isTrue();
        assertThat(current.getRole()).isNull();
        assertThat(current.getSessionId()).isNull();
        assertThat(current.getRefreshToken()).isNull();
        assertThat(users.findById(bob.getId()).orElseThrow().getName()).isEqualTo("Bob");
        customers.updateCurrentUserProfile(CustomerProfile.builder().user(User.builder().name("Alice final").build())
                .hometown("Demo edited").build());
        assertThat(customerRows.findByUserId(alice.getId()).orElseThrow().getHometown()).isEqualTo("Demo edited");
        assertThat(users.findById(alice.getId()).orElseThrow().getName()).isEqualTo("Alice final");
        assertThat(customerRows.count()).isOne();
    }

    @Test
    void twoOrdersCompetingForOneDriverRetainExactlyOneReservation() throws Exception {
        var profile = driver();
        var gate = new CyclicBarrier(2);
        var executor = Executors.newFixedThreadPool(2);
        try {
            var first = executor.submit(() -> { gate.await(10, TimeUnit.SECONDS); return allocation.reserve(alice.getId(), 901L); });
            var second = executor.submit(() -> { gate.await(10, TimeUnit.SECONDS); return allocation.reserve(alice.getId(), 902L); });
            boolean a = first.get(15, TimeUnit.SECONDS), b = second.get(15, TimeUnit.SECONDS);
            assertThat(a ^ b).isTrue();
            var retained = driverRows.findById(profile.getId()).orElseThrow();
            assertThat(retained.getReservedOrderId()).isEqualTo(a ? 901L : 902L);
            assertThat(retained.getStatus()).isEqualTo("UNAVAILABLE");
            assertThat(allocation.reserve(alice.getId(), a ? 902L : 901L)).isFalse();
            assertThat(allocation.reserve(alice.getId(), a ? 901L : 902L)).isTrue();
        } finally { executor.shutdownNow(); }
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

    @Test
    void editingOperationalDetailsDoesNotOverwriteConcurrentDriverRating() {
        DriverProfile profile = driver();
        var jdbc = new org.springframework.jdbc.core.JdbcTemplate(ratingDataSource);
        var outer = new TransactionTemplate(manager);
        outer.setIsolationLevel(org.springframework.transaction.TransactionDefinition.ISOLATION_READ_COMMITTED);
        outer.executeWithoutResult(status -> {
            var stale = driverRows.findById(profile.getId()).orElseThrow();
            var inner = new TransactionTemplate(manager);
            inner.setPropagationBehavior(org.springframework.transaction.TransactionDefinition.PROPAGATION_REQUIRES_NEW);
            // The lightweight ORM test configuration uses camelCase column names.
            inner.executeWithoutResult(other -> jdbc.update("update driver_profiles set averageRating=4 where id=?", profile.getId()));
            stale.setVehicleDetails("Updated vehicle display");
            driverRows.saveAndFlush(stale);
        });
        assertThat(driverRows.findById(profile.getId()).orElseThrow().getAverageRating()).isEqualByComparingTo("4");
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
                                jwt, authorities(role)));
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

    /** A main administrator has every area. */
    private static List<SimpleGrantedAuthority> authorities(String role) {
        var names = new java.util.ArrayList<>(List.of("ROLE_" + role));
        if (role.equals("ADMIN"))
            for (var area : com.eatzy.common.security.AdminArea.values()) names.add(area.authority());
        return names.stream().map(SimpleGrantedAuthority::new).toList();
    }
}

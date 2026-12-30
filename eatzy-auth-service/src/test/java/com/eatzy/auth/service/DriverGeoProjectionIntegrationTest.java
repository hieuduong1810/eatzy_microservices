package com.eatzy.auth.service;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

import com.eatzy.auth.domain.*;
import com.eatzy.auth.repository.*;
import com.eatzy.common.service.RedisGeoService;

import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.junit.jupiter.SpringJUnitConfig;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.*;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.*;

/** Committed SQL + simulated Redis faults; Lua/Redis behavior is verified separately in common. */
@SpringJUnitConfig({
    RefreshTokenIntegrationTest.TestConfiguration.class,
    ProfileOwnershipIntegrationTest.Extra.class
})
class DriverGeoProjectionIntegrationTest {
    @Autowired DriverGeoProjectionRepository rows;
    @Autowired DriverProfileRepository profiles;
    @Autowired UserRepository users;
    @Autowired RoleRepository roles;
    @Autowired DriverReservationRepository reservations;
    @Autowired DriverCompletedTripRepository trips;
    @Autowired DriverReservationService allocation;
    @Autowired com.eatzy.auth.kafka.AuthMessagePublisher publisher;
    Role role;
    @Autowired DriverGeoProjectionService projection;
    @Autowired DriverProfileService service;
    @Autowired UserService accounts;
    @Autowired RedisGeoService geo;
    @Autowired PlatformTransactionManager manager;
    DriverProfile profile;
    DriverGeoProjectionWorker worker;
    TransactionTemplate tx;

    @BeforeEach
    void setup() {
        rows.deleteAll();
        reset(geo, publisher);
        org.springframework.security.core.context.SecurityContextHolder.clearContext();
        role = new Role();
        role.setName("DRIVER");
        role.setActive(true);
        role = roles.saveAndFlush(role);
        tx = new TransactionTemplate(manager);
        worker = new DriverGeoProjectionWorker(rows, geo, manager);
        var user =
                users.saveAndFlush(
                        User.builder()
                                .email(UUID.randomUUID() + "@example.test")
                                .password("synthetic")
                                .isActive(true)
                                .role(role)
                                .build());
        profile =
                profiles.saveAndFlush(
                        DriverKycTestData.approved(
                                DriverProfile.builder()
                                        .user(user)
                                        .completedTrips(0)
                                        .codLimit(BigDecimal.ZERO)
                                        .status("AVAILABLE")
                                        .currentLatitude(new BigDecimal("10.5"))
                                        .currentLongitude(new BigDecimal("106.5"))
                                        .build()));
    }

    @AfterEach
    void clean() {
        rows.deleteAll();
        trips.deleteAll();
        reservations.deleteAll();
        profiles.deleteById(profile.getId());
        users.deleteById(profile.getUser().getId());
        roles.deleteById(role.getId());
        org.springframework.security.core.context.SecurityContextHolder.clearContext();
    }

    DriverGeoProjection row() {
        return rows.findById(profile.getUser().getId()).orElseThrow();
    }

    void stage(String status, boolean seed) {
        tx.executeWithoutResult(
                s -> {
                    var p = profiles.findLockedById(profile.getId()).orElseThrow();
                    p.setStatus(status);
                    projection.stage(p, seed);
                });
    }

    void asOwner() {
        var jwt =
                org.springframework.security.oauth2.jwt.Jwt.withTokenValue("synthetic")
                        .header("alg", "none")
                        .subject(profile.getUser().getEmail())
                        .claim("user", Map.of("id", profile.getUser().getId()))
                        .build();
        org.springframework.security.core.context.SecurityContextHolder.getContext()
                .setAuthentication(
                        new org.springframework.security.oauth2.server.resource.authentication
                                .JwtAuthenticationToken(
                                jwt,
                                List.of(
                                        new org.springframework.security.core.authority
                                                .SimpleGrantedAuthority("ROLE_DRIVER"))));
    }

    @Test
    void actualOnlineOfflineCommandsCommitWithoutRedisAndCoalesceTheirIntent() throws Exception {
        asOwner();
        assertThat(service.goOnline().getStatus()).isEqualTo("AVAILABLE");
        assertThat(row().isOnline()).isTrue();
        assertThat(service.goOffline().getStatus()).isEqualTo("OFFLINE");
        assertThat(row().isOnline()).isFalse();
        verifyNoInteractions(geo);
        verify(publisher)
                .publishDriverOnlineEvent(
                        argThat(e -> e.getDriverId().equals(profile.getUser().getId())));
    }

    @Test
    void actualOnlineCommandRollsBackWithItsCallerAndLeavesNoGeoIntent() {
        tx.executeWithoutResult(
                s -> profiles.findLockedById(profile.getId()).orElseThrow().setStatus("OFFLINE"));
        asOwner();
        tx.executeWithoutResult(
                s -> {
                    try {
                        service.goOnline();
                    } catch (Exception ex) {
                        throw new IllegalStateException(ex);
                    }
                    s.setRollbackOnly();
                });
        assertThat(profiles.findById(profile.getId()).orElseThrow().getStatus())
                .isEqualTo("OFFLINE");
        assertThat(rows.count()).isZero();
        verifyNoInteractions(geo);
    }

    @Test
    void concurrentOnlineOfflineCommandsKeepSqlAndLatestIntentConsistent() throws Exception {
        var pool = Executors.newFixedThreadPool(2);
        var start = new CountDownLatch(1);
        try {
            var a =
                    pool.submit(
                            () -> {
                                asOwner();
                                start.await();
                                try {
                                    return service.goOnline().getStatus();
                                } finally {
                                    org.springframework.security.core.context.SecurityContextHolder
                                            .clearContext();
                                }
                            });
            var b =
                    pool.submit(
                            () -> {
                                asOwner();
                                start.await();
                                try {
                                    return service.goOffline().getStatus();
                                } finally {
                                    org.springframework.security.core.context.SecurityContextHolder
                                            .clearContext();
                                }
                            });
            start.countDown();
            a.get(15, TimeUnit.SECONDS);
            b.get(15, TimeUnit.SECONDS);
            var stored = profiles.findById(profile.getId()).orElseThrow();
            assertThat(stored.getGeoProjectionSequence()).isEqualTo(2);
            assertThat(row().isOnline()).isEqualTo(stored.getStatus().equals("AVAILABLE"));
            assertThat(rows.count()).isOne();
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void offlineAndReservationRaceCannotLoseTheHeldOrderOrPublishContradictoryState()
            throws Exception {
        var pool = Executors.newFixedThreadPool(2);
        var start = new CountDownLatch(1);
        try {
            var a =
                    pool.submit(
                            () -> {
                                start.await();
                                return allocation.reserve(profile.getUser().getId(), 77L);
                            });
            var b =
                    pool.submit(
                            () -> {
                                asOwner();
                                start.await();
                                try {
                                    service.goOffline();
                                    return true;
                                } catch (com.eatzy.common.exception.IdInvalidException expected) {
                                    return false;
                                } finally {
                                    org.springframework.security.core.context.SecurityContextHolder
                                            .clearContext();
                                }
                            });
            start.countDown();
            boolean reserved = a.get(15, TimeUnit.SECONDS);
            boolean offline = b.get(15, TimeUnit.SECONDS);
            assertThat(offline).isNotEqualTo(reserved);
            var stored = profiles.findById(profile.getId()).orElseThrow();
            assertThat(stored.getReservedOrderId()).isEqualTo(reserved ? 77L : null);
            assertThat(stored.getStatus()).isEqualTo(reserved ? "UNAVAILABLE" : "OFFLINE");
            assertThat(row().isOnline()).isEqualTo(reserved);
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void concurrentCompletionRetriesIncrementTripsAndProjectionOnlyOnce() throws Exception {
        assertThat(allocation.reserve(profile.getUser().getId(), 77L)).isTrue();
        var pool = Executors.newFixedThreadPool(2);
        var start = new CountDownLatch(1);
        try {
            Callable<Boolean> complete =
                    () -> {
                        start.await();
                        allocation.complete(profile.getUser().getId(), 77L);
                        return true;
                    };
            var a = pool.submit(complete);
            var b = pool.submit(complete);
            start.countDown();
            assertThat(a.get(15, TimeUnit.SECONDS)).isTrue();
            assertThat(b.get(15, TimeUnit.SECONDS)).isTrue();
            var stored = profiles.findById(profile.getId()).orElseThrow();
            assertThat(stored.getCompletedTrips()).isEqualTo(1);
            assertThat(stored.getGeoProjectionSequence()).isEqualTo(2);
            assertThat(trips.count()).isOne();
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    @org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable(
            named = "EATZY_AUDIT_REDIS",
            matches = "true")
    void committedCommandsProjectToRealRedisAndRepairAnOfflineFenceAfterRedisLoss()
            throws Exception {
        var connection =
                new org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory(
                        "127.0.0.1", 16379);
        connection.afterPropertiesSet();
        connection.start();
        var redis = new org.springframework.data.redis.core.RedisTemplate<String, Object>();
        redis.setConnectionFactory(connection);
        redis.setKeySerializer(
                new org.springframework.data.redis.serializer.StringRedisSerializer());
        redis.setValueSerializer(
                new org.springframework.data.redis.serializer.GenericJackson2JsonRedisSerializer());
        redis.afterPropertiesSet();
        var realGeo = new RedisGeoService(redis);
        var realWorker = new DriverGeoProjectionWorker(rows, realGeo, manager);
        Long id = profile.getUser().getId();
        try {
            asOwner();
            service.goOnline();
            assertThat(realGeo.getDriverLocation(id)).isNull();
            realWorker.publishDue();
            assertThat(realGeo.getDriverLocation(id)).isNotNull();
            service.goOffline();
            assertThat(allocation.reserve(id, 77L)).isFalse();
            realWorker.publishDue();
            assertThat(realGeo.getDriverLocation(id)).isNull();
            redis.delete("geo:drivers:state:" + id);
            realWorker.repair();
            realWorker.publishDue();
            assertThatThrownBy(
                            () ->
                                    realGeo.updateDriverLocation(
                                            id, new BigDecimal("10.5"), new BigDecimal("106.5")))
                    .hasMessageContaining("409");
            assertThat(row().isPublished()).isTrue();
        } finally {
            realGeo.removeDriverLocation(id);
            redis.delete("geo:drivers:state:" + id);
            connection.destroy();
        }
    }

    @Test
    void oldRepeatableReadSnapshotCannotMistakeANewIntentForAMissingRow() throws Exception {
        var pool = Executors.newSingleThreadExecutor();
        var snapshot = new CountDownLatch(1);
        var proceed = new CountDownLatch(1);
        try {
            var late =
                    pool.submit(
                            () ->
                                    tx.execute(
                                            s -> {
                                                users.findById(profile.getUser().getId())
                                                        .orElseThrow();
                                                snapshot.countDown();
                                                try {
                                                    if (!proceed.await(15, TimeUnit.SECONDS))
                                                        throw new IllegalStateException(
                                                                "Fixture timeout");
                                                    asOwner();
                                                    service.goOffline();
                                                    return true;
                                                } catch (Exception ex) {
                                                    throw new IllegalStateException(ex);
                                                } finally {
                                                    org.springframework.security.core.context
                                                            .SecurityContextHolder.clearContext();
                                                }
                                            }));
            assertThat(snapshot.await(15, TimeUnit.SECONDS)).isTrue();
            stage("AVAILABLE", true);
            proceed.countDown();
            assertThat(late.get(20, TimeUnit.SECONDS)).isTrue();
            assertThat(rows.count()).isOne();
            assertThat(row().isOnline()).isFalse();
            assertThat(profiles.findById(profile.getId()).orElseThrow().getGeoProjectionSequence())
                    .isEqualTo(2);
        } finally {
            proceed.countDown();
            pool.shutdownNow();
        }
    }

    @Test
    void firstIntentWritesForDifferentDriversDoNotUseMissingKeyGapReadLocks() throws Exception {
        var ids = new ArrayList<Long>();
        var owners = new ArrayList<Long>();
        var pool = Executors.newFixedThreadPool(8);
        var start = new CountDownLatch(1);
        try {
            for (int i = 0; i < 8; i++) {
                var u =
                        users.saveAndFlush(
                                User.builder()
                                        .email(UUID.randomUUID() + "@example.test")
                                        .password("synthetic")
                                        .isActive(true)
                                        .role(role)
                                        .build());
                owners.add(u.getId());
                ids.add(
                        profiles.saveAndFlush(
                                        DriverProfile.builder().user(u).status("OFFLINE").build())
                                .getId());
            }
            var futures = new ArrayList<Future<Boolean>>();
            for (Long id : ids)
                futures.add(
                        pool.submit(
                                () -> {
                                    start.await();
                                    return tx.execute(
                                            s -> {
                                                var p = profiles.findLockedById(id).orElseThrow();
                                                projection.stage(p, false);
                                                return true;
                                            });
                                }));
            start.countDown();
            for (var future : futures) assertThat(future.get(20, TimeUnit.SECONDS)).isTrue();
            assertThat(rows.count()).isEqualTo(8);
        } finally {
            start.countDown();
            pool.shutdownNow();
            for (Long id : owners) users.deleteById(id);
        }
    }

    @Test
    void genericAdministratorEditCannotTakeAHeldDriverOffline() throws Exception {
        allocation.reserve(profile.getUser().getId(), 77L);
        asOwner();
        var auth =
                org.springframework.security.core.context.SecurityContextHolder.getContext()
                        .getAuthentication();
        org.springframework.security.core.context.SecurityContextHolder.getContext()
                .setAuthentication(
                        new org.springframework.security.oauth2.server.resource.authentication
                                .JwtAuthenticationToken(
                                (org.springframework.security.oauth2.jwt.Jwt) auth.getPrincipal(),
                                List.of(
                                        new org.springframework.security.core.authority
                                                .SimpleGrantedAuthority("AREA_DRIVERS"))));
        var version = row().getProjectionVersion();
        assertThatThrownBy(
                        () ->
                                service.updateDriverProfile(
                                        DriverProfile.builder()
                                                .id(profile.getId())
                                                .status("OFFLINE")
                                                .build()))
                .hasMessageContaining("409");
        assertThat(profiles.findById(profile.getId()).orElseThrow().getStatus())
                .isEqualTo("UNAVAILABLE");
        assertThat(row().getProjectionVersion()).isEqualTo(version);
    }

    @Test
    void rollbackDoesNotPublishOrLeaveADeliveryIntentOrAdvanceSequence() {
        tx.executeWithoutResult(
                s -> {
                    var p = profiles.findLockedById(profile.getId()).orElseThrow();
                    projection.stage(p, true);
                    s.setRollbackOnly();
                });
        assertThat(rows.count()).isZero();
        assertThat(profiles.findById(profile.getId()).orElseThrow().getGeoProjectionSequence())
                .isZero();
        verifyNoInteractions(geo);
    }

    @Test
    void committedStatusAndDeliveryIntentDoNotNeedRedisAndWorkerSendsOutsideSql() {
        stage("AVAILABLE", true);
        verifyNoInteractions(geo);
        doAnswer(
                        call -> {
                            assertThat(
                                            TransactionSynchronizationManager
                                                    .isActualTransactionActive())
                                    .isFalse();
                            return null;
                        })
                .when(geo)
                .applyDriverProjection(anyLong(), anyString(), anyBoolean(), any(), any(), any());
        worker.publishDue();
        assertThat(row().isPublished()).isTrue();
        verify(geo)
                .applyDriverProjection(
                        eq(profile.getUser().getId()),
                        eq(row().getProjectionVersion()),
                        eq(true),
                        argThat(v -> v.compareTo(profile.getCurrentLatitude()) == 0),
                        argThat(v -> v.compareTo(profile.getCurrentLongitude()) == 0),
                        any());
    }

    @Test
    void workerRefusesToCallRedisInsideAnOuterSqlTransaction() {
        stage("AVAILABLE", true);
        assertThatThrownBy(() -> tx.executeWithoutResult(s -> worker.publishDue()))
                .isInstanceOf(IllegalStateException.class);
        verifyNoInteractions(geo);
        assertThat(row().isPublished()).isFalse();
    }

    @Test
    void consecutiveOnlineThenOfflineCoalesceAndPublishOnlyLatestState() {
        stage("AVAILABLE", true);
        String old = row().getProjectionVersion();
        stage("OFFLINE", false);
        assertThat(rows.count()).isOne();
        assertThat(row().getProjectionVersion()).isGreaterThan(old);
        assertThat(row().getObservedAt()).isEqualTo(Instant.EPOCH);
        worker.publishDue();
        verify(geo)
                .applyDriverProjection(
                        anyLong(), anyString(), eq(false), any(), any(), eq(Instant.EPOCH));
    }

    @Test
    void aDelayedAcknowledgementCannotEraseANewerCommittedIntent() {
        stage("AVAILABLE", true);
        var old = row();
        stage("OFFLINE", false);
        assertThat(
                        tx.<Integer>execute(
                                s -> rows.acknowledge(old.getUserId(), old.getProjectionVersion())))
                .isZero();
        assertThat(
                        tx.<Integer>execute(
                                s ->
                                        rows.retry(
                                                old.getUserId(),
                                                old.getProjectionVersion(),
                                                Instant.now().plusSeconds(60))))
                .isZero();
        assertThat(row().isPublished()).isFalse();
        assertThat(row().isOnline()).isFalse();
        worker.publishDue();
        assertThat(row().isPublished()).isTrue();
    }

    @Test
    void coalescedReservationKeepsAnUnsentOnlineObservation() {
        stage("AVAILABLE", true);
        var observed = row().getObservedAt();
        stage("UNAVAILABLE", false);
        assertThat(row().getObservedAt()).isEqualTo(observed);
        worker.publishDue();
        verify(geo)
                .applyDriverProjection(
                        anyLong(), anyString(), eq(true), any(), any(), eq(observed));
    }

    @Test
    void redisFailurePreservesSqlAndBackoffThenRetryRecovers() {
        stage("OFFLINE", false);
        doThrow(new IllegalStateException("synthetic Redis outage"))
                .when(geo)
                .applyDriverProjection(anyLong(), anyString(), anyBoolean(), any(), any(), any());
        worker.publishDue();
        assertThat(row().isPublished()).isFalse();
        assertThat(row().getNextAttemptAt()).isAfter(Instant.now());
        assertThat(profiles.findById(profile.getId()).orElseThrow().getStatus())
                .isEqualTo("OFFLINE");
        reset(geo);
        worker.publishDue();
        verifyNoInteractions(geo);
        tx.executeWithoutResult(
                s ->
                        rows.retry(
                                row().getUserId(),
                                row().getProjectionVersion(),
                                Instant.now().minusSeconds(1)));
        worker.publishDue();
        assertThat(row().isPublished()).isTrue();
    }

    @Test
    void redisSuccessFollowedBySqlAckFailureRetriesTheSameVersionAndObservation() {
        stage("AVAILABLE", true);
        var original = row();
        var transport =
                mock(
                        DriverGeoProjectionRepository.class,
                        org.mockito.AdditionalAnswers.delegatesTo(rows));
        doThrow(new IllegalStateException("synthetic ack failure"))
                .doAnswer(call -> rows.acknowledge(call.getArgument(0), call.getArgument(1)))
                .when(transport)
                .acknowledge(anyLong(), anyString());
        var retryWorker = new DriverGeoProjectionWorker(transport, geo, manager);
        retryWorker.publishDue();
        assertThat(row().isPublished()).isFalse();
        tx.executeWithoutResult(
                s ->
                        rows.retry(
                                original.getUserId(),
                                original.getProjectionVersion(),
                                Instant.now().minusSeconds(1)));
        retryWorker.publishDue();
        assertThat(row().isPublished()).isTrue();
        verify(geo, times(2))
                .applyDriverProjection(
                        anyLong(),
                        eq(original.getProjectionVersion()),
                        eq(true),
                        any(),
                        any(),
                        eq(original.getObservedAt()));
    }

    @Test
    void expiredWorkerLeaseCanBeRecoveredWithoutChangingVersionOrObservation() {
        stage("AVAILABLE", true);
        var original = row();
        assertThat(
                        tx.<Integer>execute(
                                s ->
                                        rows.claim(
                                                original.getUserId(),
                                                original.getProjectionVersion(),
                                                Instant.now(),
                                                Instant.now().plusSeconds(30))))
                .isOne();
        worker.publishDue();
        verifyNoInteractions(geo);
        tx.executeWithoutResult(
                s ->
                        rows.retry(
                                original.getUserId(),
                                original.getProjectionVersion(),
                                Instant.now().minusSeconds(1)));
        worker.publishDue();
        verify(geo)
                .applyDriverProjection(
                        anyLong(),
                        eq(original.getProjectionVersion()),
                        eq(true),
                        any(),
                        any(),
                        eq(original.getObservedAt()));
    }

    @Test
    void concurrentWorkersCannotBothClaimOneDueVersion() throws Exception {
        stage("AVAILABLE", true);
        var p = row();
        var pool = Executors.newFixedThreadPool(2);
        var start = new CountDownLatch(1);
        try {
            Callable<Integer> claim =
                    () -> {
                        start.await();
                        return tx.execute(
                                s ->
                                        rows.claim(
                                                p.getUserId(),
                                                p.getProjectionVersion(),
                                                Instant.now(),
                                                Instant.now().plusSeconds(30)));
                    };
            var a = pool.submit(claim);
            var b = pool.submit(claim);
            start.countDown();
            assertThat(List.of(a.get(15, TimeUnit.SECONDS), b.get(15, TimeUnit.SECONDS)))
                    .containsExactlyInAnyOrder(1, 0);
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void repairRequeuesPublishedRowsWithoutRefreshingObservationOrFailureBackoff() {
        stage("AVAILABLE", true);
        var original = row();
        worker.publishDue();
        reset(geo);
        worker.repair();
        assertThat(row().isPublished()).isFalse();
        assertThat(row().getObservedAt()).isEqualTo(original.getObservedAt());
        worker.publishDue();
        var future = Instant.now().plusSeconds(600);
        stage("OFFLINE", false);
        tx.executeWithoutResult(
                s -> rows.retry(row().getUserId(), row().getProjectionVersion(), future));
        worker.repair();
        worker.repair();
        assertThat(row().getNextAttemptAt())
                .isCloseTo(future, within(1, java.time.temporal.ChronoUnit.MICROS));
    }

    @Test
    void repairUsesBoundedKeysetPagesAndEventuallyWraps() {
        for (long id = 100000; id < 100205; id++) {
            var p = new DriverGeoProjection();
            p.setUserId(id);
            p.setProjectionVersion("0000000000000000001:0000000000000000001");
            p.setObservedAt(Instant.EPOCH);
            p.setPublished(true);
            p.setNextAttemptAt(Instant.now());
            rows.save(p);
        }
        worker.repair();
        assertThat(rows.findAll().stream().filter(p -> !p.isPublished()).count()).isEqualTo(100);
        worker.repair();
        assertThat(rows.findAll().stream().filter(p -> !p.isPublished()).count()).isEqualTo(200);
        worker.repair();
        assertThat(rows.findAll().stream().filter(p -> !p.isPublished()).count()).isEqualTo(205);
        worker.repair();
        worker.repair();
        assertThat(rows.count()).isEqualTo(205);
    }

    @Test
    void deletingAProfileCommitsAnOfflineTombstoneThatCanRetryAfterDeletion() {
        stage("AVAILABLE", true);
        service.deleteDriverProfile(profile.getId());
        assertThat(profiles.existsById(profile.getId())).isFalse();
        assertThat(row().isOnline()).isFalse();
        assertThat(row().getLatitude()).isNull();
        assertThat(row().getLongitude()).isNull();
        worker.publishDue();
        verify(geo)
                .applyDriverProjection(
                        anyLong(), anyString(), eq(false), any(), any(), eq(Instant.EPOCH));
    }

    @Test
    void deletingTheUserAlsoClearsProjectionCoordinatesAndKeepsAnOfflineFence() {
        stage("AVAILABLE", true);
        accounts.handleDeleteUser(profile.getUser().getId());
        assertThat(users.existsById(profile.getUser().getId())).isFalse();
        assertThat(profiles.existsById(profile.getId())).isFalse();
        assertThat(row().isOnline()).isFalse();
        assertThat(row().getLatitude()).isNull();
        assertThat(row().getLongitude()).isNull();
        worker.publishDue();
        assertThat(row().isPublished()).isTrue();
    }

    @Test
    void userDeletionCannotBypassTheActiveReservationGuard() {
        stage("AVAILABLE", true);
        tx.executeWithoutResult(
                s -> {
                    var p = profiles.findLockedById(profile.getId()).orElseThrow();
                    p.setReservedOrderId(77L);
                });
        var version = row().getProjectionVersion();
        assertThatThrownBy(() -> accounts.handleDeleteUser(profile.getUser().getId()))
                .hasMessageContaining("409");
        assertThat(users.existsById(profile.getUser().getId())).isTrue();
        assertThat(row().getProjectionVersion()).isEqualTo(version);
        assertThat(row().isOnline()).isTrue();
    }

    @Test
    void coordinatesAreValidatedBeforeOfflineSqlWriteToo() {
        assertThatThrownBy(
                        () ->
                                service.updateDriverLocation(
                                        profile.getUser().getId(),
                                        new BigDecimal("90"),
                                        BigDecimal.ZERO))
                .hasMessageContaining("400");
        assertThat(profiles.findById(profile.getId()).orElseThrow().getCurrentLatitude())
                .isEqualByComparingTo("10.5");
        assertThat(rows.count()).isZero();
    }
}

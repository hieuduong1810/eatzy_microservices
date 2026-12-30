package com.eatzy.auth.service;

import static org.assertj.core.api.Assertions.*;

import com.eatzy.auth.domain.*;
import com.eatzy.auth.domain.res.driverProfile.DriverKycRevisionDTO;
import com.eatzy.auth.repository.*;
import com.eatzy.common.constant.StatusEnum;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;

import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.test.context.junit.jupiter.SpringJUnitConfig;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.*;
import java.util.concurrent.*;

/**
 * Real committed transactions, no outer rollback test; the same driver-row locks serve KYC and
 * allocation.
 */
@SpringJUnitConfig({
    RefreshTokenIntegrationTest.TestConfiguration.class,
    ProfileOwnershipIntegrationTest.Extra.class
})
class DriverKycRevisionIntegrationTest {
    @Autowired DriverKycRevisionService kyc;
    @Autowired DriverProfileService service;
    @Autowired DriverReservationService allocation;
    @Autowired DriverKycRevisionRepository revisions;
    @Autowired DriverProfileRepository profiles;
    @Autowired DriverReservationRepository reservations;
    @Autowired DriverCompletedTripRepository trips;
    @Autowired AddressRepository addresses;
    @Autowired UserRepository users;
    @Autowired RoleRepository roles;
    final ObjectMapper json = new ObjectMapper();
    User owner, other, admin;
    DriverProfile profile;

    @BeforeEach
    void setup() {
        cleanData();
        var driverRole = new Role();
        driverRole.setName("DRIVER");
        driverRole.setActive(true);
        driverRole = roles.saveAndFlush(driverRole);
        var adminRole = new Role();
        adminRole.setName("ADMIN");
        adminRole.setActive(true);
        adminRole = roles.saveAndFlush(adminRole);
        owner = user("kyc-owner", driverRole);
        other = user("kyc-other", driverRole);
        admin = user("kyc-admin", adminRole);
        profile =
                profiles.saveAndFlush(
                        DriverKycTestData.approved(
                                DriverProfile.builder()
                                        .user(owner)
                                        .status("AVAILABLE")
                                        .currentLatitude(new BigDecimal("10.7"))
                                        .currentLongitude(new BigDecimal("106.6"))
                                        .codLimit(new BigDecimal("1000"))
                                        .completedTrips(5)
                                        .averageRating(new BigDecimal("4.8"))
                                        .build()));
        as(owner, "DRIVER");
    }

    @AfterEach
    void clean() {
        cleanData();
        SecurityContextHolder.clearContext();
    }

    void cleanData() {
        trips.deleteAll();
        reservations.deleteAll();
        revisions.deleteAll();
        profiles.deleteAll();
        addresses.deleteAll();
        users.deleteAll();
        roles.deleteAll();
    }

    User user(String name, Role role) {
        return users.saveAndFlush(
                User.builder()
                        .name(name)
                        .email(name + "@example.test")
                        .password("synthetic-only")
                        .isActive(true)
                        .role(role)
                        .build());
    }

    void as(User user, String role) {
        var jwt =
                Jwt.withTokenValue("synthetic")
                        .header("alg", "none")
                        .subject(user.getEmail())
                        .claim("user", Map.of("id", user.getId()))
                        .build();
        SecurityContextHolder.getContext()
                .setAuthentication(
                        new JwtAuthenticationToken(
                                jwt, authorities(role)));
    }

    ObjectNode patch(String field, String value) {
        return json.createObjectNode().put(field, value);
    }

    DriverKycRevisionDTO submit() throws Exception {
        return kyc.submit(
                profile.getId(),
                new DriverKycRevisionService.Submit(0L, null, patch("vehicle_brand", "New brand")));
    }

    DriverProfile stored() {
        return profiles.findById(profile.getId()).orElseThrow();
    }

    void expectStatus(Runnable work, int status) {
        assertThatThrownBy(work::run)
                .isInstanceOfSatisfying(
                        ResponseStatusException.class,
                        e -> assertThat(e.getStatusCode().value()).isEqualTo(status));
    }

    void review(DriverKycRevisionDTO draft, String decision, String reason) throws Exception {
        as(admin, "ADMIN");
        kyc.review(
                profile.getId(),
                draft.id(),
                new DriverKycRevisionService.Decision(draft.lockVersion(), decision, reason));
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "{}",
                "[]",
                "null",
                "{\"vehicle_year\":\"2025\"}",
                "{\"vehicle_year\":2025.5}",
                "{\"vehicle_year\":999}",
                "{\"vehicle_year\":10000}",
                "{\"bank_name\":true}",
                "{\"driver_license_expiry\":\"2025-02-30\"}"
            })
    void invalidDraftPayloadsAreRejectedWithoutAnyHistory(String body) throws Exception {
        assertThatThrownBy(
                        () ->
                                kyc.submit(
                                        profile.getId(),
                                        new DriverKycRevisionService.Submit(
                                                0L, null, json.readTree(body))))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(revisions.count()).isZero();
        assertThat(stored().getNextKycRevisionNumber()).isZero();
    }

    @Test
    void explicitNullIsPreservedInPendingSnapshotAndDoesNotClearTheActiveField() throws Exception {
        var draft =
                kyc.submit(
                        profile.getId(),
                        new DriverKycRevisionService.Submit(
                                0L, null, json.createObjectNode().putNull("bank_branch")));
        assertThat(draft.documents().path("bank_branch").isNull()).isTrue();
        assertThat(stored().getBankBranch()).isNotNull();
        review(draft, "APPROVE", null);
        assertThat(stored().getBankBranch()).isNull();
    }

    @Test
    void historyIsPrivateQueueIsAdminOnlyAndPageSizeIsCapped() throws Exception {
        submit();
        as(other, "DRIVER");
        assertThatThrownBy(() -> kyc.history(profile.getId(), PageRequest.of(0, 10)))
                .isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> kyc.pending(PageRequest.of(0, 10)))
                .isInstanceOf(AccessDeniedException.class);
        as(owner, "DRIVER");
        var own = kyc.history(profile.getId(), PageRequest.of(0, 500));
        assertThat(own.getMeta().getPageSize()).isEqualTo(100);
        assertThat(own.getMeta().getTotal()).isEqualTo(2);
        as(admin, "ADMIN");
        assertThat(kyc.pending(PageRequest.of(0, 500)).getMeta().getTotal()).isOne();
    }

    @Test
    void deletingTheProfileCascadesItsPrivateRevisionHistory() throws Exception {
        submit();
        assertThat(revisions.count()).isEqualTo(2);
        service.deleteDriverProfile(profile.getId());
        assertThat(profiles.existsById(profile.getId())).isFalse();
        assertThat(revisions.count()).isZero();
    }

    @Test
    void deletingAReservedProfileIsRefusedAndKeepsBothHistoryAndReservation() throws Exception {
        var draft=submit();assertThat(allocation.reserve(owner.getId(),77L)).isTrue();
        expectStatus(()->service.deleteDriverProfile(profile.getId()),409);
        assertThat(stored().getReservedOrderId()).isEqualTo(77L);assertThat(revisions.count()).isEqualTo(2);
        assertThat(stored().getPendingKycRevisionId()).isEqualTo(draft.id());
    }

    @Test
    void databaseRejectsASecondPendingMarkerForTheSameDriver() throws Exception {
        var draft = submit();
        var duplicate = new DriverKycRevision();
        duplicate.setDriverProfileId(profile.getId());
        duplicate.setRevisionNumber(99);
        duplicate.setPendingProfileId(profile.getId());
        duplicate.setStatus("PENDING");
        duplicate.setDocuments(draft.documents().toString());
        duplicate.setSubmittedAt(java.time.Instant.now());
        duplicate.setReviewSource("DRIVER_SUBMISSION");
        assertThatThrownBy(() -> revisions.saveAndFlush(duplicate))
                .isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
        assertThat(revisions.count()).isEqualTo(2);
        assertThat(stored().getPendingKycRevisionId()).isEqualTo(draft.id());
    }

    @Test
    void pendingEditKeepsApprovedDocumentsAndExistingAndNewReservationsWorking() throws Exception {
        var before = DriverKycDocuments.snapshot(stored());
        assertThat(allocation.reserve(owner.getId(), 77L)).isTrue();
        var draft = submit();
        var active = stored();
        assertThat(DriverKycDocuments.snapshot(active)).isEqualTo(before);
        assertThat(active.getReservedOrderId()).isEqualTo(77L);
        assertThat(active.getStatus()).isEqualTo("UNAVAILABLE");
        assertThat(active.getCodLimit()).isEqualByComparingTo("1000");
        assertThat(active.getCompletedTrips()).isEqualTo(5);
        assertThat(DriverKycEligibility.eligible(active)).isTrue();
        assertThat(draft.status()).isEqualTo("PENDING");
        assertThat(draft.revisionNumber()).isEqualTo(2);
        assertThat(revisions.count()).isEqualTo(2);
        var dto = service.getDriverProfileById(profile.getId());
        assertThat(dto.getKycRevisionState().activeRevisionNumber()).isOne();
        assertThat(
                        dto.getKycRevisionState()
                                .pendingRevision()
                                .documents()
                                .path("vehicle_brand")
                                .asText())
                .isEqualTo("New brand");
        allocation.complete(owner.getId(), 77L);
        assertThat(allocation.reserve(owner.getId(), 88L)).isTrue();
    }

    @Test
    void approvalPromotesOnlyDocumentFieldsWithoutResettingTheLiveReservation() throws Exception {
        assertThat(allocation.reserve(owner.getId(), 77L)).isTrue();
        var draft = submit();
        review(draft, "APPROVE", null);
        var active = stored();
        assertThat(active.getVehicleBrand()).isEqualTo("New brand");
        assertThat(active.getActiveKycRevisionId()).isEqualTo(draft.id());
        assertThat(active.getPendingKycRevisionId()).isNull();
        assertThat(active.getReservedOrderId()).isEqualTo(77L);
        assertThat(active.getStatus()).isEqualTo("UNAVAILABLE");
        assertThat(active.getCompletedTrips()).isEqualTo(5);
        assertThat(active.getCodLimit()).isEqualByComparingTo("1000");
        assertThat(active.getAverageRating()).isEqualByComparingTo("4.8");
        var approved = revisions.findById(draft.id()).orElseThrow();
        assertThat(approved.getReviewedBy()).isEqualTo(admin.getId());
        assertThat(approved.getStatus()).isEqualTo("APPROVED");
    }

    @Test
    void rejectionKeepsTheApprovedVersionAndResubmissionCreatesNewHistory() throws Exception {
        var draft = submit();
        var before = DriverKycDocuments.snapshot(stored());
        review(draft, "REJECT", "Please provide a readable document");
        assertThat(DriverKycDocuments.snapshot(stored())).isEqualTo(before);
        assertThat(DriverKycEligibility.eligible(stored())).isTrue();
        assertThat(revisions.findById(draft.id()).orElseThrow().getReviewReason())
                .isEqualTo("Please provide a readable document");
        as(owner, "DRIVER");
        var replacement =
                kyc.submit(
                        profile.getId(),
                        new DriverKycRevisionService.Submit(
                                1L, null, patch("vehicle_brand", "Another brand")));
        assertThat(replacement.revisionNumber()).isEqualTo(3);
        assertThat(replacement.id()).isNotEqualTo(draft.id());
        assertThat(revisions.count()).isEqualTo(3);
    }

    @Test
    void aReviewerCannotApproveAnOlderUnseenDraftVersion() throws Exception {
        var original = submit();
        var updated =
                kyc.submit(
                        profile.getId(),
                        new DriverKycRevisionService.Submit(
                                1L,
                                original.lockVersion(),
                                patch("vehicle_model", "Changed model")));
        assertThat(updated.id()).isEqualTo(original.id());
        assertThat(updated.lockVersion()).isGreaterThan(original.lockVersion());
        as(admin, "ADMIN");
        assertThatThrownBy(
                        () ->
                                kyc.review(
                                        profile.getId(),
                                        original.id(),
                                        new DriverKycRevisionService.Decision(
                                                original.lockVersion(), "APPROVE", null)))
                .isInstanceOfSatisfying(
                        ResponseStatusException.class,
                        e -> assertThat(e.getStatusCode()).isEqualTo(HttpStatus.CONFLICT));
        assertThat(stored().getVehicleBrand()).isEqualTo("Synthetic");
        kyc.review(
                profile.getId(),
                updated.id(),
                new DriverKycRevisionService.Decision(updated.lockVersion(), "APPROVE", null));
        assertThat(stored().getVehicleBrand()).isEqualTo("New brand");
        assertThat(stored().getVehicleModel()).isEqualTo("Changed model");
    }

    @Test
    void retryingTheSameCompatibilityPutDoesNotCreateAnotherRevisionOrChangeLiveData()
            throws Exception {
        var input = DriverProfile.builder().id(profile.getId()).vehicleBrand("New brand").build();
        var first = service.updateDriverProfile(input);
        var second = service.updateDriverProfile(input);
        assertThat(first.getKycRevisionState().pendingRevision().id())
                .isEqualTo(second.getKycRevisionState().pendingRevision().id());
        assertThat(first.getKycRevisionState().pendingRevision().lockVersion())
                .isEqualTo(second.getKycRevisionState().pendingRevision().lockVersion());
        assertThat(stored().getVehicleBrand()).isEqualTo("Synthetic");
        assertThat(revisions.count()).isEqualTo(2);
    }

    @Test
    void twoEditorsUsingTheSameDraftVersionCannotSilentlyOverwriteEachOther() throws Exception {
        var draft = submit();
        var pool = Executors.newFixedThreadPool(2);
        var start = new CountDownLatch(1);
        try {
            Callable<Integer> change =
                    () -> {
                        as(owner, "DRIVER");
                        start.await();
                        try {
                            kyc.submit(
                                    profile.getId(),
                                    new DriverKycRevisionService.Submit(
                                            1L,
                                            draft.lockVersion(),
                                            patch(
                                                    "vehicle_model",
                                                    Thread.currentThread().getName())));
                            return 200;
                        } catch (ResponseStatusException ex) {
                            return ex.getStatusCode().value();
                        } finally {
                            SecurityContextHolder.clearContext();
                        }
                    };
            var a = pool.submit(change);
            var b = pool.submit(change);
            start.countDown();
            assertThat(List.of(a.get(20, TimeUnit.SECONDS), b.get(20, TimeUnit.SECONDS)))
                    .containsExactlyInAnyOrder(200, 409);
            assertThat(revisions.count()).isEqualTo(2);
        } finally {
            pool.shutdownNow();
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"status", "reservedOrderId", "national_id_status", "user", "codLimit"})
    void documentPatchCannotInjectWorkingStateOwnershipOrApproval(String field) throws Exception {
        assertThatThrownBy(
                        () ->
                                kyc.submit(
                                        profile.getId(),
                                        new DriverKycRevisionService.Submit(
                                                0L, null, patch(field, "APPROVED"))))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(revisions.count()).isZero();
        assertThat(stored().getActiveKycRevisionId()).isNull();
        assertThat(stored().getNextKycRevisionNumber()).isZero();
    }

    @ParameterizedTest
    @ValueSource(strings = {"OTHER", "CUSTOMER", "REVIEW_AS_DRIVER"})
    void unauthorizedActorsCannotSubmitOrReview(String actor) throws Exception {
        if (actor.equals("OTHER")) as(other, "DRIVER");
        else as(owner, actor.equals("CUSTOMER") ? "CUSTOMER" : "DRIVER");
        if (actor.equals("REVIEW_AS_DRIVER"))
            assertThatThrownBy(
                            () ->
                                    kyc.review(
                                            profile.getId(),
                                            99L,
                                            new DriverKycRevisionService.Decision(
                                                    0L, "APPROVE", null)))
                    .isInstanceOf(AccessDeniedException.class);
        else assertThatThrownBy(this::submit).isInstanceOf(AccessDeniedException.class);
        assertThat(revisions.count()).isZero();
    }

    @Test
    void incompleteDraftCannotReplaceTheApprovedSnapshot() throws Exception {
        var patch = json.createObjectNode().putNull("national_id_front");
        var draft =
                kyc.submit(profile.getId(), new DriverKycRevisionService.Submit(0L, null, patch));
        as(admin, "ADMIN");
        assertThatThrownBy(
                        () ->
                                kyc.review(
                                        profile.getId(),
                                        draft.id(),
                                        new DriverKycRevisionService.Decision(
                                                draft.lockVersion(), "APPROVE", null)))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(stored().getNationalIdFront()).isEqualTo("https://images.example.test/id-front");
        assertThat(revisions.findById(draft.id()).orElseThrow().getStatus()).isEqualTo("PENDING");
    }

    @Test
    void expiredDraftIsRejectedButTheUnexpiredApprovedDocumentsRemainEligible() throws Exception {
        var draft =
                kyc.submit(
                        profile.getId(),
                        new DriverKycRevisionService.Submit(
                                0L, null, patch("driver_license_expiry", "2000-01-01")));
        as(admin, "ADMIN");
        assertThatThrownBy(
                        () ->
                                kyc.review(
                                        profile.getId(),
                                        draft.id(),
                                        new DriverKycRevisionService.Decision(
                                                draft.lockVersion(), "APPROVE", null)))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(DriverKycEligibility.eligible(stored())).isTrue();
    }

    @Test
    void expiredActiveDocumentsBlockNewOrdersButAnExistingTripCanFinish() throws Exception {
        assertThat(allocation.reserve(owner.getId(), 77L)).isTrue();
        profile = stored();
        profile.setDriverLicenseExpiry(LocalDate.of(2000, 1, 1));
        profiles.saveAndFlush(profile);
        assertThat(allocation.reserve(owner.getId(), 77L)).isTrue();
        allocation.complete(owner.getId(), 77L);
        assertThat(stored().getStatus()).isEqualTo("OFFLINE");
        assertThat(allocation.reserve(owner.getId(), 88L)).isFalse();
    }

    @Test
    void initialApplicationUsesExistingReviewWorkflowAndCannotReceiveOrdersBeforeApproval()
            throws Exception {
        profile = stored();
        profile.setNationalIdStatus(StatusEnum.PENDING);
        profiles.saveAndFlush(profile);
        assertThat(allocation.reserve(owner.getId(), 77L)).isFalse();
        assertThatThrownBy(this::submit).isInstanceOf(ResponseStatusException.class);
        service.updateDriverProfile(
                DriverProfile.builder().id(profile.getId()).vehicleBrand("Initial edit").build());
        assertThat(stored().getVehicleBrand()).isEqualTo("Initial edit");
        assertThat(revisions.count()).isZero();
        as(admin, "ADMIN");
        service.updateDriverProfile(
                DriverProfile.builder()
                        .id(profile.getId())
                        .nationalIdStatus(StatusEnum.APPROVED)
                        .build());
        assertThat(revisions.count()).isOne();
        assertThat(stored().getActiveKycRevisionId()).isNotNull();
        assertThat(allocation.reserve(owner.getId(), 77L)).isTrue();
    }

    @Test
    void legacyBaselineRecordsNoInventedReviewerOrApprovalDate() throws Exception {
        var draft = submit();
        var baseline = revisions.findById(draft.baseRevisionId()).orElseThrow();
        assertThat(baseline.getReviewSource()).isEqualTo("LEGACY_BASELINE");
        assertThat(baseline.getReviewedBy()).isNull();
        assertThat(baseline.getReviewedAt()).isNull();
    }

    @Test
    void rejectedReviewNeedsAReasonAndDecisionsAreNotAppliedTwice() throws Exception {
        var draft = submit();
        as(admin, "ADMIN");
        assertThatThrownBy(
                        () ->
                                kyc.review(
                                        profile.getId(),
                                        draft.id(),
                                        new DriverKycRevisionService.Decision(
                                                draft.lockVersion(), "REJECT", " ")))
                .isInstanceOf(IllegalArgumentException.class);
        kyc.review(
                profile.getId(),
                draft.id(),
                new DriverKycRevisionService.Decision(draft.lockVersion(), "APPROVE", null));
        assertThatThrownBy(
                        () ->
                                kyc.review(
                                        profile.getId(),
                                        draft.id(),
                                        new DriverKycRevisionService.Decision(
                                                draft.lockVersion(), "REJECT", "later")))
                .isInstanceOf(ResponseStatusException.class);
        assertThat(stored().getActiveKycRevisionId()).isEqualTo(draft.id());
        assertThat(revisions.count()).isEqualTo(2);
    }

    @Test
    void corruptStoredPayloadCannotLeakIdentityOrBankFragmentsInExceptionChains() throws Exception {
        var draft = submit();
        var broken = revisions.findById(draft.id()).orElseThrow();
        broken.setDocuments("invalid NEVER_LOG_PRIVATE_ID");
        revisions.saveAndFlush(broken);
        assertThatThrownBy(() -> kyc.history(profile.getId(), PageRequest.of(0, 20)))
                .isInstanceOfSatisfying(
                        IllegalStateException.class,
                        e -> {
                            assertThat(e.getMessage()).doesNotContain("NEVER_LOG_PRIVATE_ID");
                            assertThat(e.getCause()).isNull();
                        });
    }

    @Test
    void approvalAndReservationSerializeWithoutLosingEitherResult() throws Exception {
        var draft = submit();
        var pool = Executors.newFixedThreadPool(2);
        var start = new CountDownLatch(1);
        try {
            var approve =
                    pool.submit(
                            () -> {
                                as(admin, "ADMIN");
                                start.await();
                                try {
                                    return kyc.review(
                                            profile.getId(),
                                            draft.id(),
                                            new DriverKycRevisionService.Decision(
                                                    draft.lockVersion(), "APPROVE", null));
                                } finally {
                                    SecurityContextHolder.clearContext();
                                }
                            });
            var reserve =
                    pool.submit(
                            () -> {
                                start.await();
                                return allocation.reserve(owner.getId(), 77L);
                            });
            start.countDown();
            approve.get(20, TimeUnit.SECONDS);
            assertThat(reserve.get(20, TimeUnit.SECONDS)).isTrue();
            assertThat(stored().getVehicleBrand()).isEqualTo("New brand");
            assertThat(stored().getReservedOrderId()).isEqualTo(77L);
            assertThat(stored().getStatus()).isEqualTo("UNAVAILABLE");
        } finally {
            pool.shutdownNow();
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

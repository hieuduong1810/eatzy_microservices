package com.eatzy.auth.service;

import com.eatzy.auth.domain.*;
import com.eatzy.auth.domain.res.driverProfile.*;
import com.eatzy.auth.repository.*;
import com.eatzy.common.constant.StatusEnum;
import com.eatzy.common.dto.ResultPaginationDTO;
import com.eatzy.common.exception.IdInvalidException;
import com.eatzy.common.util.SecurityUtils;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

import org.springframework.beans.BeanWrapperImpl;
import org.springframework.data.domain.*;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.Instant;
import java.util.*;

@Service
public class DriverKycRevisionService {
    public record Submit(Long baseRevisionNumber, Long expectedVersion, JsonNode documents) {}

    public record Decision(Long expectedVersion, String decision, String reason) {}

    private static final List<String> APPROVALS =
            List.of(
                    "nationalIdStatus",
                    "profilePhotoStatus",
                    "driverLicenseStatus",
                    "bankAccountStatus",
                    "vehicleRegistrationStatus",
                    "vehicleInsuranceStatus",
                    "vehiclePhotoStatus",
                    "criminalRecordStatus");
    private static final List<String> REVIEW_FIELDS =
            List.of(
                    "status",
                    "codLimit",
                    "averageRating",
                    "completedTrips",
                    "reservedOrderId",
                    "nationalIdStatus",
                    "profilePhotoStatus",
                    "driverLicenseStatus",
                    "bankAccountStatus",
                    "vehicleRegistrationStatus",
                    "vehicleInsuranceStatus",
                    "vehiclePhotoStatus",
                    "criminalRecordStatus",
                    "nationalIdRejectionReason",
                    "profilePhotoRejectionReason",
                    "driverLicenseRejectionReason",
                    "bankAccountRejectionReason",
                    "vehicleRegistrationRejectionReason",
                    "vehicleInsuranceRejectionReason",
                    "vehiclePhotoRejectionReason",
                    "criminalRecordRejectionReason");
    private final DriverProfileRepository profiles;
    private final DriverKycRevisionRepository revisions;

    public DriverKycRevisionService(
            DriverProfileRepository profiles, DriverKycRevisionRepository revisions) {
        this.profiles = profiles;
        this.revisions = revisions;
    }

    /** Called only while DriverProfileService holds the shared driver-row lock. */
    public boolean stageCompatibilityUpdate(DriverProfile profile, DriverProfile input)
            throws IdInvalidException {
        if (profile.getActiveKycRevisionId() == null && !DriverKycEligibility.allApproved(profile))
            return false;
        ObjectNode patch = DriverKycDocuments.legacyChanges(profile, input);
        if (patch.isEmpty()) return false;
        requireWrite(profile);
        var before = new BeanWrapperImpl(profile);
        var request = new BeanWrapperImpl(input);
        for (String field : REVIEW_FIELDS) {
            Object value = request.getPropertyValue(field);
            if (value != null && !Objects.equals(value, before.getPropertyValue(field)))
                throw conflict(
                        "Update operational/review fields separately from a document revision");
        }
        stage(profile, new Submit(activeNumber(profile, true), null, patch), true);
        return true;
    }

    @Transactional(rollbackFor = Exception.class)
    public DriverKycRevisionDTO submit(Long profileId, Submit request) throws IdInvalidException {
        DriverProfile profile = locked(profileId);
        requireWrite(profile);
        return dto(stage(profile, request, false));
    }

    private DriverKycRevision stage(DriverProfile profile, Submit request, boolean compatibility)
            throws IdInvalidException {
        if (request == null
                || request.baseRevisionNumber() == null
                || request.baseRevisionNumber() < 0)
            throw new IllegalArgumentException("Base revision is required");
        if (profile.getActiveKycRevisionId() == null && !DriverKycEligibility.allApproved(profile))
            throw conflict(
                    "Complete the initial application before submitting an approved-profile"
                        + " revision");
        long current = activeNumber(profile, true);
        if (current != request.baseRevisionNumber())
            throw conflict("Approved profile changed; reload before submitting");
        DriverKycRevision pending =
                profile.getPendingKycRevisionId() == null
                        ? null
                        : ownedRevision(
                                profile,
                                revisions
                                        .findLocked(profile.getPendingKycRevisionId())
                                        .orElseThrow(
                                                () -> conflict("Pending revision is missing")));
        if (pending != null
                && (!"PENDING".equals(pending.getStatus())
                        || !Objects.equals(
                                pending.getBaseRevisionId(), profile.getActiveKycRevisionId())))
            throw conflict("Pending revision no longer matches the approved profile");
        if (!compatibility
                && pending != null
                && !Objects.equals(request.expectedVersion(), pending.getLockVersion()))
            throw conflict("Draft changed; reload before submitting");
        if (!compatibility && pending == null && request.expectedVersion() != null)
            throw conflict("Draft was already reviewed; reload before submitting");
        var base =
                pending == null
                        ? DriverKycDocuments.snapshot(profile)
                        : DriverKycDocuments.decode(
                                pending.getDocuments(), pending.getPayloadSchema());
        var merged = DriverKycDocuments.merge(base, request.documents());
        if (pending != null && merged.equals(base)) return pending;
        if (profile.getActiveKycRevisionId() == null) capture(profile, null, "LEGACY_BASELINE");
        if (pending == null) {
            pending = new DriverKycRevision();
            pending.setDriverProfileId(profile.getId());
            pending.setRevisionNumber(next(profile));
            pending.setBaseRevisionId(profile.getActiveKycRevisionId());
            pending.setPendingProfileId(profile.getId());
            pending.setStatus("PENDING");
            pending.setReviewSource("DRIVER_SUBMISSION");
        }
        pending.setDocuments(DriverKycDocuments.encode(merged));
        pending.setSubmittedBy(actor());
        pending.setSubmittedAt(Instant.now());
        pending = revisions.saveAndFlush(pending);
        profile.setPendingKycRevisionId(pending.getId());
        profiles.saveAndFlush(profile);
        return pending;
    }

    @Transactional(rollbackFor = Exception.class)
    public DriverKycRevisionDTO review(Long profileId, Long revisionId, Decision request)
            throws IdInvalidException {
        if (!isAdmin()) throw new AccessDeniedException("Administrator required");
        var profile = locked(profileId);
        var revision =
                ownedRevision(
                        profile, revisions.findLocked(revisionId).orElseThrow(() -> notFound()));
        if (request == null || request.expectedVersion() == null || request.expectedVersion() < 0)
            throw new IllegalArgumentException("Revision version is required");
        if (!Objects.equals(request.expectedVersion(), revision.getLockVersion()))
            throw conflict("Draft changed; review the latest contents");
        if (!"PENDING".equals(revision.getStatus())
                || !Objects.equals(profile.getPendingKycRevisionId(), revisionId))
            throw conflict("Revision was already reviewed");
        if (!Objects.equals(profile.getActiveKycRevisionId(), revision.getBaseRevisionId()))
            throw conflict("Approved base changed");
        String decision = Objects.toString(request.decision(), "").toUpperCase(Locale.ROOT);
        if (!Set.of("APPROVE", "REJECT").contains(decision))
            throw new IllegalArgumentException("Invalid review decision");
        String reason = request.reason() == null ? null : request.reason().trim();
        if (reason != null && reason.length() > 1000
                || decision.equals("REJECT") && (reason == null || reason.isBlank()))
            throw new IllegalArgumentException(
                    "A rejection reason of at most 1000 characters is required");
        if (decision.equals("APPROVE")) {
            var documents =
                    DriverKycDocuments.decode(revision.getDocuments(), revision.getPayloadSchema());
            var candidate = new DriverProfile();
            DriverKycDocuments.apply(candidate, documents);
            if (!DriverKycEligibility.completeDocuments(candidate, DriverKycEligibility.today()))
                throw new IllegalArgumentException(
                        "Complete valid documents are required for approval");
            DriverKycDocuments.apply(profile, documents);
            markApproved(profile);
            profile.setActiveKycRevisionId(revisionId);
            revision.setStatus("APPROVED");
        } else revision.setStatus("REJECTED");
        revision.setPendingProfileId(null);
        revision.setReviewedBy(actor());
        revision.setReviewedAt(Instant.now());
        revision.setReviewReason(reason);
        revision.setReviewSource("ADMIN_REVIEW");
        profile.setPendingKycRevisionId(null);
        profiles.saveAndFlush(profile);
        revision = revisions.saveAndFlush(revision);
        return dto(revision);
    }

    /** Initial application's legacy admin approval is captured once; future edits are revisions. */
    public void captureInitialApproval(DriverProfile profile, boolean newApproval)
            throws IdInvalidException {
        if (profile.getActiveKycRevisionId() != null || !DriverKycEligibility.allApproved(profile))
            return;
        if (newApproval
                && !DriverKycEligibility.completeDocuments(profile, DriverKycEligibility.today()))
            throw new IllegalArgumentException(
                    "Complete valid documents are required for approval");
        if (newApproval) capture(profile, actor(), "ADMIN_REVIEW");
    }

    private void capture(DriverProfile profile, Long reviewer, String source) {
        var row = new DriverKycRevision();
        row.setDriverProfileId(profile.getId());
        row.setRevisionNumber(next(profile));
        row.setStatus("APPROVED");
        row.setDocuments(DriverKycDocuments.encode(DriverKycDocuments.snapshot(profile)));
        row.setReviewSource(source);
        row.setSubmittedAt(Instant.now());
        row.setReviewedBy(reviewer);
        if (reviewer != null) row.setReviewedAt(Instant.now());
        row = revisions.saveAndFlush(row);
        profile.setActiveKycRevisionId(row.getId());
        profiles.saveAndFlush(profile);
    }

    private long next(DriverProfile profile) {
        long next = Math.addExact(profile.getNextKycRevisionNumber(), 1);
        profile.setNextKycRevisionNumber(next);
        return next;
    }

    private void markApproved(DriverProfile profile) {
        var bean = new BeanWrapperImpl(profile);
        for (String field : APPROVALS) {
            bean.setPropertyValue(field, StatusEnum.APPROVED);
            bean.setPropertyValue(
                    field.substring(0, field.length() - "Status".length()) + "RejectionReason",
                    null);
        }
    }

    public DriverKycStateDTO state(DriverProfile profile) {
        long active = activeNumber(profile, false);
        var pending =
                profile.getPendingKycRevisionId() == null
                        ? null
                        : revisions
                                .findById(profile.getPendingKycRevisionId())
                                .map(r -> ownedRevision(profile, r))
                                .filter(r -> "PENDING".equals(r.getStatus()))
                                .map(this::dto)
                                .orElse(null);
        return new DriverKycStateDTO(
                active,
                profile.getActiveKycRevisionId() == null
                        && DriverKycEligibility.allApproved(profile),
                pending);
    }

    @Transactional(readOnly = true)
    public ResultPaginationDTO history(Long profileId, Pageable pageable)
            throws IdInvalidException {
        var profile = profiles.findById(profileId).orElseThrow(() -> notFound());
        requireRead(profile);
        return page(revisions.findByDriverProfileId(profileId, bounded(pageable)));
    }

    @Transactional(readOnly = true)
    public ResultPaginationDTO pending(Pageable pageable) {
        if (!isAdmin()) throw new AccessDeniedException("Administrator required");
        return page(revisions.findByStatus("PENDING", bounded(pageable)));
    }

    private Pageable bounded(Pageable p) {
        return PageRequest.of(
                p.getPageNumber(),
                Math.min(p.getPageSize(), 100),
                Sort.by(Sort.Direction.DESC, "submittedAt", "id"));
    }

    private ResultPaginationDTO page(Page<DriverKycRevision> rows) {
        var result = new ResultPaginationDTO();
        var meta = new ResultPaginationDTO.Meta();
        meta.setPage(rows.getNumber() + 1);
        meta.setPageSize(rows.getSize());
        meta.setTotal(rows.getTotalElements());
        meta.setPages(rows.getTotalPages());
        result.setMeta(meta);
        result.setResult(rows.getContent().stream().map(this::dto).toList());
        return result;
    }

    private long activeNumber(DriverProfile profile, boolean lock) {
        if (profile.getActiveKycRevisionId() == null) return 0;
        var row =
                (lock
                                ? revisions.findLocked(profile.getActiveKycRevisionId())
                                : revisions.findById(profile.getActiveKycRevisionId()))
                        .orElseThrow(() -> conflict("Approved revision is missing"));
        ownedRevision(profile, row);
        if (!"APPROVED".equals(row.getStatus())) throw conflict("Approved revision is invalid");
        return row.getRevisionNumber();
    }

    private DriverKycRevision ownedRevision(DriverProfile p, DriverKycRevision r) {
        if (!Objects.equals(r.getDriverProfileId(), p.getId())) throw notFound();
        return r;
    }

    private DriverProfile locked(Long id) {
        if (id == null || id <= 0) throw new IllegalArgumentException("Profile id is required");
        return profiles.findLockedById(id).orElseThrow(() -> notFound());
    }

    private void requireRead(DriverProfile p) throws IdInvalidException {
        if (!isAdmin() && !Objects.equals(p.getUser().getId(), actor()))
            throw new AccessDeniedException("Driver profile does not belong to caller");
    }

    private void requireWrite(DriverProfile p) throws IdInvalidException {
        requireRead(p);
        if (!isAdmin() && !hasRole("ROLE_DRIVER"))
            throw new AccessDeniedException("Driver role required");
    }

    private boolean hasRole(String role) {
        var a = SecurityContextHolder.getContext().getAuthentication();
        return a != null
                && a.isAuthenticated()
                && a.getAuthorities().stream().anyMatch(g -> g.getAuthority().equals(role));
    }

    private boolean isAdmin() {
        return hasRole("AREA_DRIVERS");
    }

    private Long actor() throws IdInvalidException {
        Long id = SecurityUtils.getCurrentUserId();
        if (id <= 0) throw new AccessDeniedException("Authenticated identity required");
        return id;
    }

    private static ResponseStatusException conflict(String reason) {
        return new ResponseStatusException(HttpStatus.CONFLICT, reason);
    }

    private static ResponseStatusException notFound() {
        return new ResponseStatusException(HttpStatus.NOT_FOUND, "KYC revision not found");
    }

    private DriverKycRevisionDTO dto(DriverKycRevision r) {
        return new DriverKycRevisionDTO(
                r.getId(),
                r.getDriverProfileId(),
                r.getRevisionNumber(),
                r.getBaseRevisionId(),
                r.getLockVersion(),
                r.getStatus(),
                DriverKycDocuments.decode(r.getDocuments(), r.getPayloadSchema()),
                r.getSubmittedBy(),
                r.getSubmittedAt(),
                r.getReviewedBy(),
                r.getReviewedAt(),
                r.getReviewReason(),
                r.getReviewSource());
    }
}

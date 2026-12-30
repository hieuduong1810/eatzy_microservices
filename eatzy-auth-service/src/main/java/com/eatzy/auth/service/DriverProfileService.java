package com.eatzy.auth.service;

import com.eatzy.auth.domain.DriverProfile;
import com.eatzy.auth.domain.User;
import com.eatzy.auth.domain.res.driverProfile.ResDriverProfileDTO;
import com.eatzy.auth.mapper.DriverProfileMapper;
import com.eatzy.auth.repository.DriverProfileRepository;
import com.eatzy.common.dto.ResultPaginationDTO;
import com.eatzy.common.exception.IdInvalidException;
import com.eatzy.common.service.RedisGeoService;
import com.eatzy.common.util.SecurityUtils;

import lombok.extern.slf4j.Slf4j;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.util.Optional;

@Service
@Slf4j
public class DriverProfileService {
    private final DriverProfileRepository driverProfileRepository;
    private final UserService userService;
    private final DriverProfileMapper driverProfileMapper;
    private final DriverGeoProjectionService geoProjection;
    private final com.eatzy.auth.kafka.AuthMessagePublisher authMessagePublisher;
    private final DriverKycRevisionService kyc;

    public DriverProfileService(
            DriverProfileRepository driverProfileRepository,
            UserService userService,
            DriverProfileMapper driverProfileMapper,
            DriverGeoProjectionService geoProjection,
            com.eatzy.auth.kafka.AuthMessagePublisher authMessagePublisher,
            DriverKycRevisionService kyc) {
        this.driverProfileRepository = driverProfileRepository;
        this.userService = userService;
        this.driverProfileMapper = driverProfileMapper;
        this.geoProjection = geoProjection;
        this.authMessagePublisher = authMessagePublisher;
        this.kyc = kyc;
    }

    public boolean existsByUserId(Long userId) {
        return driverProfileRepository.existsByUserId(userId);
    }

    private DriverProfile getDriverProfileEntityById(Long id) throws IdInvalidException {
        return this.driverProfileRepository
                .findLockedById(id)
                .orElseThrow(
                        () -> new IdInvalidException("Driver profile not found with id: " + id));
    }

    @Transactional(readOnly = true)
    public ResDriverProfileDTO getDriverProfileById(Long id) {
        Optional<DriverProfile> profileOpt = this.driverProfileRepository.findById(id);
        return profileOpt.map(this::privateDTO).orElse(null);
    }

    @Transactional(readOnly = true)
    public ResDriverProfileDTO getDriverProfileByUserId(Long userId) {
        Optional<DriverProfile> profileOpt = this.driverProfileRepository.findByUserId(userId);
        return profileOpt.map(driverProfileMapper::convertToResDriverProfileDTO).orElse(null);
    }

    public DriverProfile getCurrentDriverProfile() throws IdInvalidException {
        String email =
                SecurityUtils.getCurrentUserLogin()
                        .orElseThrow(() -> new IdInvalidException("User is not logged in"));

        User currentUser = this.userService.handleGetUserByUsername(email);
        if (currentUser == null) {
            throw new IdInvalidException("User not found with email: " + email);
        }

        Optional<DriverProfile> profileOpt =
                this.driverProfileRepository.findByUserId(currentUser.getId());
        if (profileOpt.isEmpty()) {
            throw new IdInvalidException(
                    "No driver profile found for user: " + currentUser.getName());
        }

        return profileOpt.get();
    }

    @Transactional(readOnly = true)
    public ResDriverProfileDTO getCurrentDriverProfileDTO() throws IdInvalidException {
        DriverProfile profile = getCurrentDriverProfile();
        return privateDTO(profile);
    }

    @Transactional(rollbackFor = Exception.class)
    public ResDriverProfileDTO createDriverProfile(DriverProfile driverProfile)
            throws IdInvalidException {
        driverProfile.setGeoProjectionSequence(0);
        driverProfile.setActiveKycRevisionId(null);
        driverProfile.setPendingKycRevisionId(null);
        driverProfile.setNextKycRevisionNumber(0);
        if (driverProfile.getId() != 0)
            throw new IdInvalidException("New driver profile must not include an ID");
        if (!isAdmin()) {
            if (driverProfile.getUser() == null
                    || !SecurityUtils.getCurrentUserId().equals(driverProfile.getUser().getId()))
                throw new org.springframework.security.access.AccessDeniedException(
                        "Driver profile must belong to the authenticated user");
            driverProfile.setCodLimit(java.math.BigDecimal.ZERO);
            driverProfile.setCompletedTrips(0);
            driverProfile.setAverageRating(java.math.BigDecimal.ZERO);
            driverProfile.setReservedOrderId(null);
            driverProfile.setStatus("OFFLINE");
            var fields = new org.springframework.beans.BeanWrapperImpl(driverProfile);
            for (String field : APPROVAL_FIELDS)
                fields.setPropertyValue(field, com.eatzy.common.constant.StatusEnum.PENDING);
            for (String field : PROTECTED_FIELDS) {
                if (field.endsWith("RejectionReason")) fields.setPropertyValue(field, null);
            }
        }
        // check user exists
        if (driverProfile.getUser() != null) {
            User user = this.userService.getUserById(driverProfile.getUser().getId());
            if (user == null) {
                throw new IdInvalidException(
                        "User not found with id: " + driverProfile.getUser().getId());
            }

            // check if profile already exists for this user
            if (this.existsByUserId(user.getId())) {
                throw new IdInvalidException(
                        "Driver profile already exists for user id: " + user.getId());
            }

            // Somebody who applies also says who they are
            driverProfile.setUser(
                    isAdmin()
                            ? user
                            : userService.updateCurrentPersonalDetails(driverProfile.getUser()));
        } else {
            throw new IdInvalidException("User is required");
        }

        DriverProfile savedProfile = driverProfileRepository.save(driverProfile);
        kyc.captureInitialApproval(savedProfile, isAdmin());
        geoProjection.stage(savedProfile, false);
        return privateDTO(savedProfile);
    }

    @Transactional(rollbackFor = Exception.class)
    public ResDriverProfileDTO updateDriverProfile(DriverProfile driverProfile)
            throws IdInvalidException {
        DriverProfile currentProfile = getDriverProfileEntityById(driverProfile.getId());
        boolean approvalChanged = false;
        var reviewInput = new org.springframework.beans.BeanWrapperImpl(driverProfile);
        var reviewCurrent = new org.springframework.beans.BeanWrapperImpl(currentProfile);
        for (String field : APPROVAL_FIELDS) {
            Object value = reviewInput.getPropertyValue(field);
            if (value != null
                    && !java.util.Objects.equals(value, reviewCurrent.getPropertyValue(field)))
                approvalChanged = true;
        }
        if (!isAdmin()) {
            if (!SecurityUtils.getCurrentUserId().equals(currentProfile.getUser().getId()))
                throw new org.springframework.security.access.AccessDeniedException(
                        "Driver profile does not belong to caller");
            var request = new org.springframework.beans.BeanWrapperImpl(driverProfile);
            var current = new org.springframework.beans.BeanWrapperImpl(currentProfile);
            for (String field : PROTECTED_FIELDS) {
                Object value = request.getPropertyValue(field);
                if (value != null
                        && !java.util.Objects.equals(value, current.getPropertyValue(field)))
                    throw new org.springframework.security.access.AccessDeniedException(
                            "Only administrators may change " + field);
            }
            for (String field : APPROVAL_FIELDS) {
                Object value = request.getPropertyValue(field);
                if (value != null
                        && !java.util.Objects.equals(value, current.getPropertyValue(field)))
                    throw new org.springframework.security.access.AccessDeniedException(
                            "Only administrators may approve documents");
            }
        }

        if (kyc.stageCompatibilityUpdate(currentProfile, driverProfile))
            return privateDTO(currentProfile);

        if (!isAdmin()) reopenRejected(reviewInput, reviewCurrent);

        // update basic fields
        if (driverProfile.getVehicleDetails() != null) {
            currentProfile.setVehicleDetails(driverProfile.getVehicleDetails());
        }
        if (driverProfile.getStatus() != null) {
            if (currentProfile.getReservedOrderId() != null
                    && !java.util.Objects.equals(
                            driverProfile.getStatus(), currentProfile.getStatus()))
                throw new org.springframework.web.server.ResponseStatusException(
                        org.springframework.http.HttpStatus.CONFLICT,
                        "Driver has an active order reservation");
            currentProfile.setStatus(driverProfile.getStatus());
        }
        if (driverProfile.getCurrentLatitude() != null
                || driverProfile.getCurrentLongitude() != null)
            RedisGeoService.validateCoordinates(
                    currentProfile.getUser().getId(),
                    driverProfile.getCurrentLatitude() != null
                            ? driverProfile.getCurrentLatitude()
                            : currentProfile.getCurrentLatitude(),
                    driverProfile.getCurrentLongitude() != null
                            ? driverProfile.getCurrentLongitude()
                            : currentProfile.getCurrentLongitude());
        if (driverProfile.getCurrentLatitude() != null) {
            currentProfile.setCurrentLatitude(driverProfile.getCurrentLatitude());
        }
        if (driverProfile.getCurrentLongitude() != null) {
            currentProfile.setCurrentLongitude(driverProfile.getCurrentLongitude());
        }
        if (driverProfile.getCodLimit() != null) {
            currentProfile.setCodLimit(driverProfile.getCodLimit());
        }
        if (driverProfile.getAutoAccept() != null) {
            currentProfile.setAutoAccept(driverProfile.getAutoAccept());
        }

        // update documents and vehicle details...
        if (driverProfile.getNationalIdFront() != null)
            currentProfile.setNationalIdFront(driverProfile.getNationalIdFront());
        if (driverProfile.getNationalIdBack() != null)
            currentProfile.setNationalIdBack(driverProfile.getNationalIdBack());
        if (driverProfile.getNationalIdNumber() != null)
            currentProfile.setNationalIdNumber(driverProfile.getNationalIdNumber());
        if (driverProfile.getNationalIdStatus() != null)
            currentProfile.setNationalIdStatus(driverProfile.getNationalIdStatus());
        if (driverProfile.getNationalIdRejectionReason() != null)
            currentProfile.setNationalIdRejectionReason(
                    driverProfile.getNationalIdRejectionReason());

        if (driverProfile.getProfilePhoto() != null)
            currentProfile.setProfilePhoto(driverProfile.getProfilePhoto());
        if (driverProfile.getProfilePhotoStatus() != null)
            currentProfile.setProfilePhotoStatus(driverProfile.getProfilePhotoStatus());
        if (driverProfile.getProfilePhotoRejectionReason() != null)
            currentProfile.setProfilePhotoRejectionReason(
                    driverProfile.getProfilePhotoRejectionReason());

        if (driverProfile.getDriverLicenseImage() != null)
            currentProfile.setDriverLicenseImage(driverProfile.getDriverLicenseImage());
        if (driverProfile.getDriverLicenseNumber() != null)
            currentProfile.setDriverLicenseNumber(driverProfile.getDriverLicenseNumber());
        if (driverProfile.getDriverLicenseClass() != null)
            currentProfile.setDriverLicenseClass(driverProfile.getDriverLicenseClass());
        if (driverProfile.getDriverLicenseExpiry() != null)
            currentProfile.setDriverLicenseExpiry(driverProfile.getDriverLicenseExpiry());
        if (driverProfile.getDriverLicenseStatus() != null)
            currentProfile.setDriverLicenseStatus(driverProfile.getDriverLicenseStatus());
        if (driverProfile.getDriverLicenseRejectionReason() != null)
            currentProfile.setDriverLicenseRejectionReason(
                    driverProfile.getDriverLicenseRejectionReason());

        if (driverProfile.getBankName() != null)
            currentProfile.setBankName(driverProfile.getBankName());
        if (driverProfile.getBankBranch() != null)
            currentProfile.setBankBranch(driverProfile.getBankBranch());
        if (driverProfile.getBankAccountHolder() != null)
            currentProfile.setBankAccountHolder(driverProfile.getBankAccountHolder());
        if (driverProfile.getBankAccountNumber() != null)
            currentProfile.setBankAccountNumber(driverProfile.getBankAccountNumber());
        if (driverProfile.getTaxCode() != null)
            currentProfile.setTaxCode(driverProfile.getTaxCode());
        if (driverProfile.getBankAccountImage() != null)
            currentProfile.setBankAccountImage(driverProfile.getBankAccountImage());
        if (driverProfile.getBankAccountStatus() != null)
            currentProfile.setBankAccountStatus(driverProfile.getBankAccountStatus());
        if (driverProfile.getBankAccountRejectionReason() != null)
            currentProfile.setBankAccountRejectionReason(
                    driverProfile.getBankAccountRejectionReason());

        if (driverProfile.getVehicleType() != null)
            currentProfile.setVehicleType(driverProfile.getVehicleType());
        if (driverProfile.getVehicleBrand() != null)
            currentProfile.setVehicleBrand(driverProfile.getVehicleBrand());
        if (driverProfile.getVehicleModel() != null)
            currentProfile.setVehicleModel(driverProfile.getVehicleModel());
        if (driverProfile.getVehicleLicensePlate() != null)
            currentProfile.setVehicleLicensePlate(driverProfile.getVehicleLicensePlate());
        if (driverProfile.getVehicleYear() != null)
            currentProfile.setVehicleYear(driverProfile.getVehicleYear());

        if (driverProfile.getVehicleRegistrationImage() != null)
            currentProfile.setVehicleRegistrationImage(driverProfile.getVehicleRegistrationImage());
        if (driverProfile.getVehicleRegistrationStatus() != null)
            currentProfile.setVehicleRegistrationStatus(
                    driverProfile.getVehicleRegistrationStatus());
        if (driverProfile.getVehicleRegistrationRejectionReason() != null)
            currentProfile.setVehicleRegistrationRejectionReason(
                    driverProfile.getVehicleRegistrationRejectionReason());

        if (driverProfile.getVehicleInsuranceImage() != null)
            currentProfile.setVehicleInsuranceImage(driverProfile.getVehicleInsuranceImage());
        if (driverProfile.getVehicleInsuranceExpiry() != null)
            currentProfile.setVehicleInsuranceExpiry(driverProfile.getVehicleInsuranceExpiry());
        if (driverProfile.getVehicleInsuranceStatus() != null)
            currentProfile.setVehicleInsuranceStatus(driverProfile.getVehicleInsuranceStatus());
        if (driverProfile.getVehicleInsuranceRejectionReason() != null)
            currentProfile.setVehicleInsuranceRejectionReason(
                    driverProfile.getVehicleInsuranceRejectionReason());

        if (driverProfile.getVehiclePhoto() != null)
            currentProfile.setVehiclePhoto(driverProfile.getVehiclePhoto());
        if (driverProfile.getVehiclePhotoStatus() != null)
            currentProfile.setVehiclePhotoStatus(driverProfile.getVehiclePhotoStatus());
        if (driverProfile.getVehiclePhotoRejectionReason() != null)
            currentProfile.setVehiclePhotoRejectionReason(
                    driverProfile.getVehiclePhotoRejectionReason());

        if (driverProfile.getCriminalRecordImage() != null)
            currentProfile.setCriminalRecordImage(driverProfile.getCriminalRecordImage());
        if (driverProfile.getCriminalRecordNumber() != null)
            currentProfile.setCriminalRecordNumber(driverProfile.getCriminalRecordNumber());
        if (driverProfile.getCriminalRecordIssueDate() != null)
            currentProfile.setCriminalRecordIssueDate(driverProfile.getCriminalRecordIssueDate());
        if (driverProfile.getCriminalRecordStatus() != null)
            currentProfile.setCriminalRecordStatus(driverProfile.getCriminalRecordStatus());
        if (driverProfile.getCriminalRecordRejectionReason() != null)
            currentProfile.setCriminalRecordRejectionReason(
                    driverProfile.getCriminalRecordRejectionReason());

        DriverProfile savedProfile = driverProfileRepository.save(currentProfile);
        kyc.captureInitialApproval(savedProfile, isAdmin() && approvalChanged);
        geoProjection.stage(savedProfile, false);
        return privateDTO(savedProfile);
    }

    /** Legacy status mutation has no order identity; use reservation/release commands instead. */
    public void updateDriverProfileStatusByUserId(Long userId, String status)
            throws IdInvalidException {
        throw new org.springframework.web.server.ResponseStatusException(
                org.springframework.http.HttpStatus.CONFLICT,
                "Use the order-scoped driver reservation or release command");
    }

    // GPS can commit between loading the user/profile and taking the profile lock. A
    // fresh statement snapshot avoids ER_CHECKREAD on modern MariaDB; row locks still
    // serialize status/reservation writes and the SQL projection commits atomically.
    @Transactional(isolation = Isolation.READ_COMMITTED, rollbackFor = Exception.class)
    public ResDriverProfileDTO goOnline() throws IdInvalidException {
        String currentUserEmail =
                SecurityUtils.getCurrentUserLogin()
                        .orElseThrow(() -> new IdInvalidException("User not authenticated"));

        User driver = this.userService.handleGetUserByUsername(currentUserEmail);
        if (driver == null) {
            throw new IdInvalidException("Driver not found with email: " + currentUserEmail);
        }

        Optional<DriverProfile> profileOpt =
                driverProfileRepository.findLockedByUserId(driver.getId());
        if (!profileOpt.isPresent()) {
            throw new IdInvalidException("Driver profile not found for user id: " + driver.getId());
        }

        DriverProfile profile = profileOpt.get();

        if (profile.getCurrentLatitude() == null || profile.getCurrentLongitude() == null) {
            throw new IdInvalidException("Driver location must be set before going online");
        }

        requireEligible(driver, profile);
        if (!DriverKycEligibility.eligible(profile))
            throw new IdInvalidException("Approved valid driver documents required");
        if (profile.getReservedOrderId() != null || "BUSY".equals(profile.getStatus()))
            throw new IdInvalidException("Driver has an active order reservation");
        profile.setStatus("AVAILABLE");
        DriverProfile savedProfile = driverProfileRepository.save(profile);

        geoProjection.stage(savedProfile, true);
        log.info("Driver {} is ONLINE; GEO projection queued", driver.getId());

        // Publish DriverOnlineEvent so order-service can assign waiting orders (matches
        // eatzy_backend)
        {
            authMessagePublisher.publishDriverOnlineEvent(
                    new com.eatzy.common.event.DriverOnlineEvent(
                            driver.getId(),
                            profile.getCurrentLatitude(),
                            profile.getCurrentLongitude()));
        }

        return driverProfileMapper.convertToResDriverProfileDTO(savedProfile);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED, rollbackFor = Exception.class)
    public ResDriverProfileDTO goOffline() throws IdInvalidException {
        String currentUserEmail =
                SecurityUtils.getCurrentUserLogin()
                        .orElseThrow(() -> new IdInvalidException("User not authenticated"));

        User driver = this.userService.handleGetUserByUsername(currentUserEmail);
        if (driver == null) {
            throw new IdInvalidException("Driver not found with email: " + currentUserEmail);
        }

        Optional<DriverProfile> profileOpt =
                driverProfileRepository.findLockedByUserId(driver.getId());
        if (!profileOpt.isPresent()) {
            throw new IdInvalidException("Driver profile not found for user id: " + driver.getId());
        }

        DriverProfile profile = profileOpt.get();
        if (profile.getReservedOrderId() != null || "BUSY".equals(profile.getStatus()))
            throw new IdInvalidException("Driver has an active order reservation");
        profile.setStatus("OFFLINE");
        DriverProfile savedProfile = driverProfileRepository.save(profile);

        geoProjection.stage(savedProfile, false);
        log.info("Driver {} is OFFLINE; GEO projection queued", driver.getId());

        return driverProfileMapper.convertToResDriverProfileDTO(savedProfile);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED, rollbackFor = Exception.class)
    public void updateDriverLocation(
            Long userId, java.math.BigDecimal latitude, java.math.BigDecimal longitude)
            throws IdInvalidException {
        RedisGeoService.validateCoordinates(userId, latitude, longitude);
        Optional<DriverProfile> profileOpt = driverProfileRepository.findLockedByUserId(userId);
        if (profileOpt.isPresent()) {
            DriverProfile profile = profileOpt.get();
            profile.setCurrentLatitude(latitude);
            profile.setCurrentLongitude(longitude);
            driverProfileRepository.save(profile);

            geoProjection.stage(
                    profile,
                    java.util.Set.of("AVAILABLE", "UNAVAILABLE").contains(profile.getStatus()));
        } else {
            throw new IdInvalidException("Driver profile not found for user id: " + userId);
        }
    }

    @Transactional(readOnly = true)
    public ResultPaginationDTO getAllDriverProfiles(
            Specification<DriverProfile> spec, Pageable pageable) {
        Page<com.eatzy.auth.domain.res.driverProfile.DriverPageRow> page =
                this.driverProfileRepository.findBy(
                        spec == null ? (root, query, cb) -> null : spec,
                        query -> query.as(com.eatzy.auth.domain.res.driverProfile.DriverPageRow.class).page(pageable));
        ResultPaginationDTO result = new ResultPaginationDTO();
        ResultPaginationDTO.Meta meta = new ResultPaginationDTO.Meta();
        meta.setPage(pageable.getPageNumber() + 1);
        meta.setPageSize(pageable.getPageSize());
        meta.setTotal(page.getTotalElements());
        meta.setPages(page.getTotalPages());
        result.setMeta(meta);

        result.setResult(
                page.getContent().stream()
                        .map(driverProfileMapper::convertToResDriverProfileDTO)
                        .collect(java.util.stream.Collectors.toList()));

        return result;
    }

    @Transactional
    public void deleteDriverProfile(Long id) {
        this.driverProfileRepository
                .findLockedById(id)
                .ifPresent(
                        profile -> {
                            if (profile.getReservedOrderId() != null)
                                throw new org.springframework.web.server.ResponseStatusException(
                                        org.springframework.http.HttpStatus.CONFLICT,
                                        "Driver has an active order reservation");
                            // Break the inverse cascade path before removal; otherwise flushing
                            // User can persist
                            // the removed profile again. The DB cascades its private KYC history.
                            profile.setStatus("OFFLINE");
                            geoProjection.stage(profile, false);
                            if (profile.getUser() != null) profile.getUser().setDriverProfile(null);
                            this.driverProfileRepository.delete(profile);
                            this.driverProfileRepository.flush();
                        });
    }

    public long countDriversByStatus(String status) {
        return this.driverProfileRepository.countByStatus(status);
    }

    /**
     * Legacy increment cannot distinguish retries; complete an order-scoped reservation instead.
     */
    public void incrementCompletedTrips(Long userId) throws IdInvalidException {
        throw new org.springframework.web.server.ResponseStatusException(
                org.springframework.http.HttpStatus.CONFLICT,
                "Use the order-scoped completed-trip command with orderId");
    }

    /**
     * Validate driver user IDs against SQL business rules. Matches eatzy_backend STEP 2: Query SQL
     * to validate business rules (COD limit, status).
     *
     * @param userIds List of driver user IDs (from Redis GEO)
     * @param minCodLimit Minimum COD limit required (null for non-COD orders)
     * @return List of validated driver user IDs
     */
    @Transactional(readOnly = true)
    public java.util.List<Long> validateDriversByUserIds(
            java.util.List<Long> userIds, java.math.BigDecimal minCodLimit) {
        if (userIds == null || userIds.isEmpty()) {
            return java.util.Collections.emptyList();
        }

        if (userIds.size() > 500)
            throw new IllegalArgumentException("At most 500 driver IDs can be validated");
        java.util.List<DriverProfile> validProfiles;
        if (minCodLimit != null) {
            // COD order: check status = AVAILABLE AND codLimit >= totalAmount
            log.info("💰 Validating COD limit >= {} for {} drivers", minCodLimit, userIds.size());
            validProfiles = driverProfileRepository.findByUserIdsWithCodLimit(userIds, minCodLimit);
        } else {
            // Non-COD order: just check status = AVAILABLE
            log.info("💳 Validating AVAILABLE status for {} drivers", userIds.size());
            validProfiles = driverProfileRepository.findByUserIds(userIds);
        }

        log.info("✅ {} drivers passed SQL validation", validProfiles.size());

        return validProfiles.stream()
                .filter(DriverKycEligibility::eligible)
                .map(dp -> dp.getUser().getId())
                .collect(java.util.stream.Collectors.toList());
    }

    private static final String[] APPROVAL_FIELDS = {
        "nationalIdStatus",
        "profilePhotoStatus",
        "driverLicenseStatus",
        "bankAccountStatus",
        "vehicleRegistrationStatus",
        "vehicleInsuranceStatus",
        "vehiclePhotoStatus",
        "criminalRecordStatus"
    };
    private static final String[] PROTECTED_FIELDS = {
        "codLimit",
        "completedTrips",
        "averageRating",
        "status",
        "reservedOrderId",
        "nationalIdRejectionReason",
        "profilePhotoRejectionReason",
        "driverLicenseRejectionReason",
        "bankAccountRejectionReason",
        "vehicleRegistrationRejectionReason",
        "vehicleInsuranceRejectionReason",
        "vehiclePhotoRejectionReason",
        "criminalRecordRejectionReason"
    };

    /** An applicant who replaces a rejected document puts it back in the queue. */
    private static void reopenRejected(
            org.springframework.beans.BeanWrapper input,
            org.springframework.beans.BeanWrapper current) {
        for (String status : APPROVAL_FIELDS) {
            if (current.getPropertyValue(status) != com.eatzy.common.constant.StatusEnum.REJECTED)
                continue;
            String document = status.substring(0, status.length() - "Status".length());
            for (String field : java.util.List.of(document, document + "Image", document + "Front", document + "Back")) {
                if (!current.isReadableProperty(field)) continue;
                Object sent = input.getPropertyValue(field);
                if (sent == null || sent.equals(current.getPropertyValue(field))) continue;
                current.setPropertyValue(status, com.eatzy.common.constant.StatusEnum.PENDING);
                current.setPropertyValue(document + "RejectionReason", null);
            }
        }
    }

    private boolean isAdmin() {
        var auth =
                org.springframework.security.core.context.SecurityContextHolder.getContext()
                        .getAuthentication();
        return auth != null
                && auth.getAuthorities().stream()
                        .anyMatch(a -> "AREA_DRIVERS".equals(a.getAuthority()));
    }

    private ResDriverProfileDTO privateDTO(DriverProfile profile) {
        var dto = driverProfileMapper.convertToResDriverProfileDTO(profile);
        dto.setKycRevisionState(kyc.state(profile));
        return dto;
    }

    private void requireEligible(User driver, DriverProfile profile) throws IdInvalidException {
        if (!Boolean.TRUE.equals(driver.getIsActive())
                || !com.eatzy.auth.util.SecurityUtil.authorities(driver.getRole())
                        .contains("ROLE_DRIVER"))
            throw new IdInvalidException("Active driver account required");
        var lat = profile.getCurrentLatitude();
        var lon = profile.getCurrentLongitude();
        if (lat == null
                || lon == null
                || lat.abs().compareTo(java.math.BigDecimal.valueOf(90)) > 0
                || lon.abs().compareTo(java.math.BigDecimal.valueOf(180)) > 0)
            throw new IdInvalidException("Valid coordinates required");
    }
}

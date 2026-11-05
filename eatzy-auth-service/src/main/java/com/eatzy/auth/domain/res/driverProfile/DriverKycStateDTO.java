package com.eatzy.auth.domain.res.driverProfile;

public record DriverKycStateDTO(
        long activeRevisionNumber, boolean legacyApproved, DriverKycRevisionDTO pendingRevision) {}

package com.eatzy.auth.domain.res.driverProfile;

import com.fasterxml.jackson.databind.JsonNode;

import java.time.Instant;

public record DriverKycRevisionDTO(
        Long id,
        Long driverProfileId,
        long revisionNumber,
        Long baseRevisionId,
        long lockVersion,
        String status,
        JsonNode documents,
        Long submittedBy,
        Instant submittedAt,
        Long reviewedBy,
        Instant reviewedAt,
        String reason,
        String reviewSource) {}

package com.eatzy.auth.controller;

import com.eatzy.auth.domain.res.driverProfile.*;
import com.eatzy.auth.service.*;
import com.eatzy.common.dto.ResultPaginationDTO;
import com.eatzy.common.exception.IdInvalidException;

import org.springframework.data.domain.Pageable;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1")
public class DriverKycRevisionController {
    private final DriverKycRevisionService revisions;
    private final DriverProfileService profiles;

    public DriverKycRevisionController(
            DriverKycRevisionService revisions, DriverProfileService profiles) {
        this.revisions = revisions;
        this.profiles = profiles;
    }

    @PostMapping("/driver-profiles/{profileId}/kyc-revisions")
    @PreAuthorize("(hasRole('DRIVER') or hasAuthority('AREA_DRIVERS')) and @authAccess.driverProfile(#profileId)")
    public ResDriverProfileDTO submit(
            @PathVariable Long profileId, @RequestBody DriverKycRevisionService.Submit request)
            throws IdInvalidException {
        revisions.submit(profileId, request);
        return profiles.getDriverProfileById(profileId);
    }

    @GetMapping("/driver-profiles/{profileId}/kyc-revisions")
    @PreAuthorize("@authAccess.driverProfile(#profileId)")
    public ResultPaginationDTO history(@PathVariable Long profileId, Pageable pageable)
            throws IdInvalidException {
        return revisions.history(profileId, pageable);
    }

    @GetMapping("/driver-kyc-revisions/pending")
    @PreAuthorize("hasAuthority('AREA_DRIVERS')")
    public ResultPaginationDTO pending(Pageable pageable) {
        return revisions.pending(pageable);
    }

    @PostMapping("/driver-profiles/{profileId}/kyc-revisions/{revisionId}/review")
    @PreAuthorize("hasAuthority('AREA_DRIVERS')")
    public ResDriverProfileDTO review(
            @PathVariable Long profileId,
            @PathVariable Long revisionId,
            @RequestBody DriverKycRevisionService.Decision request)
            throws IdInvalidException {
        revisions.review(profileId, revisionId, request);
        return profiles.getDriverProfileById(profileId);
    }
}

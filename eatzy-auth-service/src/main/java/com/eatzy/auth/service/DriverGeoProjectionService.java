package com.eatzy.auth.service;

import com.eatzy.auth.domain.*;
import com.eatzy.auth.repository.DriverGeoProjectionRepository;
import com.eatzy.common.service.RedisGeoService;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;

import java.time.Instant;
import java.util.*;

@Service
public class DriverGeoProjectionService {
    private final DriverGeoProjectionRepository rows;

    public DriverGeoProjectionService(DriverGeoProjectionRepository rows) {
        this.rows = rows;
    }

    /** Caller holds the shared, refreshed profile row lock. Never performs Redis I/O. */
    @Transactional(propagation = Propagation.MANDATORY)
    public void stage(DriverProfile profile, boolean seedPosition) {
        boolean online =
                Set.of("AVAILABLE", "UNAVAILABLE")
                        .contains(Objects.toString(profile.getStatus(), ""));
        if (seedPosition && online)
            RedisGeoService.validateCoordinates(
                    profile.getUser().getId(),
                    profile.getCurrentLatitude(),
                    profile.getCurrentLongitude());
        long sequence = Math.incrementExact(profile.getGeoProjectionSequence());
        profile.setGeoProjectionSequence(sequence);
        String version = String.format(Locale.ROOT, "%019d:%019d", profile.getId(), sequence);
        Long id = profile.getUser().getId();
        // Atomic upsert is a current SQL write, even if this transaction already has an older
        // MariaDB repeatable-read snapshot. Do not SELECT a missing row before inserting it.
        rows.stage(
                id,
                version,
                online,
                online ? profile.getCurrentLatitude() : null,
                online ? profile.getCurrentLongitude() : null,
                online && seedPosition ? Instant.now() : Instant.EPOCH,
                online && seedPosition,
                Instant.now());
    }
}

package com.eatzy.auth.service;

import com.eatzy.auth.event.UserDeletionRequested;
import com.eatzy.auth.repository.DriverProfileRepository;

import org.springframework.context.event.EventListener;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@Component
public class DriverGeoDeletionListener {
    private final DriverProfileRepository profiles;
    private final DriverGeoProjectionService projection;

    public DriverGeoDeletionListener(
            DriverProfileRepository profiles, DriverGeoProjectionService projection) {
        this.profiles = profiles;
        this.projection = projection;
    }

    @EventListener
    @Transactional(propagation = Propagation.MANDATORY)
    public void beforeUserDeletion(UserDeletionRequested event) {
        profiles.findLockedByUserId(event.userId())
                .ifPresent(
                        profile -> {
                            if (profile.getReservedOrderId() != null)
                                throw new ResponseStatusException(
                                        HttpStatus.CONFLICT,
                                        "Driver has an active order reservation");
                            profile.setStatus("OFFLINE");
                            projection.stage(profile, false);
                        });
    }
}

package com.eatzy.auth.service;

import com.eatzy.auth.domain.DriverCompletedTrip;
import com.eatzy.auth.domain.DriverProfile;
import com.eatzy.auth.repository.DriverCompletedTripRepository;
import com.eatzy.auth.repository.DriverProfileRepository;
import com.eatzy.auth.util.SecurityUtil;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class DriverReservationService {
    private final DriverProfileRepository drivers;
    private final DriverGeoProjectionService geoProjection;
    private final DriverCompletedTripRepository trips;
    private final com.eatzy.auth.repository.DriverReservationRepository reservations;

    public DriverReservationService(
            DriverProfileRepository drivers,
            DriverCompletedTripRepository trips,
            com.eatzy.auth.repository.DriverReservationRepository reservations,
            DriverGeoProjectionService geoProjection) {
        this.geoProjection = geoProjection;
        this.drivers = drivers;
        this.trips = trips;
        this.reservations = reservations;
    }

    @Transactional
    public boolean reserve(Long userId, Long orderId) {
        requireOrder(orderId);
        DriverProfile driver = locked(userId);
        var previous = reservations.findById(userId + ":" + orderId);
        if (previous.isPresent() && !"RESERVED".equals(previous.get().getStatus())) return false;
        if (orderId.equals(driver.getReservedOrderId())) return true;
        if (driver.getReservedOrderId() != null
                || !"AVAILABLE".equals(driver.getStatus())
                || !DriverKycEligibility.eligible(driver)
                || !Boolean.TRUE.equals(driver.getUser().getIsActive())
                || !SecurityUtil.authorities(driver.getUser().getRole()).contains("ROLE_DRIVER"))
            return false;
        driver.setReservedOrderId(orderId);
        driver.setStatus("UNAVAILABLE");
        reservations.save(new com.eatzy.auth.domain.DriverReservation(userId, orderId, "RESERVED"));
        drivers.save(driver);
        geoProjection.stage(driver, false);
        return true;
    }

    @Transactional
    public void release(Long userId, Long orderId) {
        release(userId, orderId, false);
    }

    /** {@code goOffline}: the driver did not answer the offer, so no more orders until they come back. */
    @Transactional
    public void release(Long userId, Long orderId, boolean goOffline) {
        requireOrder(orderId);
        DriverProfile driver = locked(userId);
        // Serialize with reserve on the driver row, including when release arrives first.
        var reservation =
                reservations
                        .findById(userId + ":" + orderId)
                        .orElseGet(
                                () ->
                                        new com.eatzy.auth.domain.DriverReservation(
                                                userId, orderId, "RELEASED"));
        if (!"COMPLETED".equals(reservation.getStatus())) reservation.setStatus("RELEASED");
        reservations.save(reservation);
        if (orderId.equals(driver.getReservedOrderId())) {
            driver.setReservedOrderId(null);
            driver.setStatus(
                    !goOffline && DriverKycEligibility.eligible(driver) ? "AVAILABLE" : "OFFLINE");
            drivers.save(driver);
            geoProjection.stage(driver, false);
        }
    }

    @Transactional
    public void complete(Long userId, Long orderId) {
        requireOrder(orderId);
        DriverProfile driver = locked(userId);
        var previous = trips.findById(orderId);
        if (previous.isPresent()) {
            if (!userId.equals(previous.get().getDriverUserId()))
                throw new IllegalArgumentException("Order belongs to another driver");
            return;
        }
        if (!orderId.equals(driver.getReservedOrderId()))
            throw new IllegalArgumentException("Driver does not hold this order reservation");
        trips.save(new DriverCompletedTrip(orderId, userId));
        reservations.save(
                new com.eatzy.auth.domain.DriverReservation(userId, orderId, "COMPLETED"));
        driver.setCompletedTrips(
                (driver.getCompletedTrips() == null ? 0 : driver.getCompletedTrips()) + 1);
        driver.setReservedOrderId(null);
        driver.setStatus(DriverKycEligibility.eligible(driver) ? "AVAILABLE" : "OFFLINE");
        drivers.save(driver);
        geoProjection.stage(driver, false);
    }

    private DriverProfile locked(Long userId) {
        return drivers.findLockedByUserId(userId)
                .orElseThrow(() -> new IllegalArgumentException("Driver profile not found"));
    }

    private void requireOrder(Long orderId) {
        if (orderId == null || orderId <= 0)
            throw new IllegalArgumentException("A positive order ID is required");
    }
}

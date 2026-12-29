package com.eatzy.auth.controller;

import com.eatzy.auth.service.DriverReservationService;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/driver-profiles/internal/{userId}")
@PreAuthorize("hasRole('INTERNAL_ORDER')")
public class DriverReservationController {
    private final DriverReservationService reservations;
    public DriverReservationController(DriverReservationService reservations) { this.reservations = reservations; }
    @PutMapping("/reservation")
    public boolean reserve(@PathVariable Long userId, @RequestParam Long orderId) { return reservations.reserve(userId, orderId); }
    @DeleteMapping("/reservation")
    public void release(@PathVariable Long userId, @RequestParam Long orderId,
            @RequestParam(defaultValue = "false") boolean goOffline) { reservations.release(userId, orderId, goOffline); }
    @PutMapping("/completed-trip")
    public void complete(@PathVariable Long userId, @RequestParam Long orderId) { reservations.complete(userId, orderId); }
}

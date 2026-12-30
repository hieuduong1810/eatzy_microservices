package com.eatzy.communication.controller;

import com.eatzy.common.exception.IdInvalidException;
import com.eatzy.common.util.SecurityUtils;
import com.eatzy.communication.push.PushApp;
import com.eatzy.communication.push.PushQueue;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

/**
 * The phone that the user is signed in on. At the sign-out the app gives its token back to Firebase, which says so at
 * the next push: then the phone is forgotten here as well.
 */
@RestController
@RequestMapping("/api/v1/notifications/devices")
public class PushDeviceController {
    private final PushQueue queue;

    public PushDeviceController(PushQueue queue) { this.queue = queue; }

    public record Device(String app, String platform, String token) {}

    @PutMapping
    public ResponseEntity<Void> register(@RequestBody Device device) throws IdInvalidException {
        queue.register(userId(), PushApp.of(device.app()), device.platform(), device.token());
        return ResponseEntity.noContent().build();
    }

    private static long userId() throws IdInvalidException {
        Long id = SecurityUtils.getCurrentUserId();
        if (id == null || id < 1) throw new IdInvalidException("Authenticated account required");
        return id;
    }
}

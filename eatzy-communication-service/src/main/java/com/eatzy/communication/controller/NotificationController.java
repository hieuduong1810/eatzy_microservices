package com.eatzy.communication.controller;

import com.eatzy.common.annotation.ApiMessage;
import com.eatzy.common.exception.IdInvalidException;
import com.eatzy.common.util.SecurityUtils;
import com.eatzy.communication.service.NotificationInbox;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/notifications")
public class NotificationController {
    private final NotificationInbox inbox;
    public NotificationController(NotificationInbox inbox) { this.inbox = inbox; }

    private long recipientId() throws IdInvalidException {
        Long id = SecurityUtils.getCurrentUserId();
        if (id == null || id < 1) throw new IdInvalidException("Authenticated account required");
        return id;
    }

    @GetMapping
    @ApiMessage("Fetch notification inbox")
    public ResponseEntity<NotificationInbox.Page> list(
            @RequestParam(name = "beforeId", required = false) Long beforeId,
            @RequestParam(name = "size", defaultValue = "50") int size) throws IdInvalidException {
        return ResponseEntity.ok(inbox.list(recipientId(), beforeId, size));
    }

    @PutMapping("/{id}/read")
    @ApiMessage("Mark notification as read")
    public ResponseEntity<Void> read(@PathVariable("id") long id) throws IdInvalidException {
        // Same response for missing/foreign records to avoid exposing their existence.
        inbox.markRead(recipientId(), id);
        return ResponseEntity.noContent().build();
    }

    @PutMapping("/read-all")
    @ApiMessage("Mark inbox as read")
    public ResponseEntity<Void> readAll() throws IdInvalidException {
        inbox.markAllRead(recipientId());
        return ResponseEntity.noContent().build();
    }
}

package com.eatzy.auth.controller;

import com.eatzy.auth.service.AuthAdmissionService;
import com.eatzy.auth.service.MediaFileService;
import com.eatzy.common.annotation.ApiMessage;
import com.eatzy.common.exception.IdInvalidException;
import com.eatzy.common.util.SecurityUtils;

import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

import java.io.IOException;
import java.time.Duration;
import java.time.Instant;

@RestController
@RequestMapping("/api/v1/files")
public class MediaFileController {
    private final MediaFileService files;
    private final AuthAdmissionService admission;

    public MediaFileController(MediaFileService files, AuthAdmissionService admission) {
        this.files = files;
        this.admission = admission;
    }

    /** {@code fileName} is the full address, because clients store it as the address of a picture. */
    public record UploadResponse(String fileName, Instant uploadedAt) {}

    @PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @ApiMessage("Upload a picture")
    public ResponseEntity<UploadResponse> upload(
            @RequestParam("file") MultipartFile file,
            @RequestParam(name = "folder", required = false) String folder)
            throws IdInvalidException, IOException {
        String email =
                SecurityUtils.getCurrentUserLogin()
                        .orElseThrow(() -> new IdInvalidException("User is not logged in"));
        admission.requireIdentity(AuthAdmissionService.Action.UPLOAD, email);
        var stored = files.store(email, folder, file.getBytes());
        // 200 and not 201: the clients that were written before this endpoint check for it
        return ResponseEntity.ok(new UploadResponse(stored.url(), stored.uploadedAt()));
    }

    /** Public, as a picture on a page cannot sign in. The id is random, and nothing lists them. */
    @GetMapping("/{id}")
    public ResponseEntity<byte[]> read(@PathVariable("id") String id) {
        var file =
                files.find(id)
                        .orElseThrow(
                                () ->
                                        new ResponseStatusException(
                                                HttpStatus.NOT_FOUND, "Picture not found"));
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType(file.getContentType()))
                .contentLength(file.getSizeBytes())
                .cacheControl(CacheControl.maxAge(Duration.ofDays(365)).cachePublic().immutable())
                .header("X-Content-Type-Options", "nosniff")
                .header(HttpHeaders.CONTENT_DISPOSITION, "inline")
                .body(file.getContent());
    }
}

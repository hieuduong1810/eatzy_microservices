package com.eatzy.auth.service;

import com.eatzy.auth.domain.MediaFile;
import com.eatzy.auth.domain.User;
import com.eatzy.auth.repository.MediaFileRepository;
import com.eatzy.auth.repository.UserRepository;
import com.eatzy.common.exception.IdInvalidException;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

/** Keeps pictures next to the accounts, so that they need no disk or service of their own. */
@Service
public class MediaFileService {
    public static final int MAX_BYTES = 5 * 1024 * 1024;

    private final MediaFileRepository files;
    private final UserRepository users;
    private final String publicBaseUrl;

    public MediaFileService(
            MediaFileRepository files,
            UserRepository users,
            @Value("${eatzy.auth.public-base-url:http://localhost:8080}") String publicBaseUrl) {
        this.files = files;
        this.users = users;
        this.publicBaseUrl = publicBaseUrl.trim().replaceAll("/+$", "");
    }

    /** The full address of the stored picture, which clients keep as it is. */
    public record Stored(String url, Instant uploadedAt) {}

    @Transactional(rollbackFor = Exception.class)
    public Stored store(String email, String folder, byte[] content) throws IdInvalidException {
        if (content == null || content.length == 0)
            throw new IdInvalidException("Choose a picture first");
        if (content.length > MAX_BYTES)
            throw new IdInvalidException("A picture can be 5 MB at most");
        String type =
                typeOf(content)
                        .orElseThrow(
                                () ->
                                        new IdInvalidException(
                                                "Only JPEG, PNG and WebP pictures can be sent"));
        User owner = users.findByEmail(email);
        if (owner == null) throw new IdInvalidException("Account not found");

        var file = new MediaFile();
        file.setId(UUID.randomUUID().toString());
        file.setOwner(owner);
        file.setFolder(folderOf(folder));
        file.setContentType(type);
        file.setSizeBytes(content.length);
        file.setContent(content);
        file.setCreatedAt(Instant.now());
        files.save(file);
        return new Stored(publicBaseUrl + "/api/v1/files/" + file.getId(), file.getCreatedAt());
    }

    @Transactional(readOnly = true)
    public Optional<MediaFile> find(String id) {
        return id == null || id.length() != 36 ? Optional.empty() : files.findById(id);
    }

    private static String folderOf(String folder) {
        String clean = folder == null ? "" : folder.replaceAll("[^A-Za-z0-9/_-]", "");
        if (clean.isBlank()) return "general";
        return clean.length() > 100 ? clean.substring(0, 100) : clean;
    }

    /** Goes by the content: the name and the type that a client gives can say anything. */
    static Optional<String> typeOf(byte[] content) {
        if (startsWith(content, 0, 0xFF, 0xD8, 0xFF)) return Optional.of("image/jpeg");
        if (startsWith(content, 0, 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A))
            return Optional.of("image/png");
        if (content.length >= 12
                && "RIFF".equals(new String(content, 0, 4, StandardCharsets.US_ASCII))
                && "WEBP".equals(new String(content, 8, 4, StandardCharsets.US_ASCII)))
            return Optional.of("image/webp");
        return Optional.empty();
    }

    private static boolean startsWith(byte[] content, int from, int... expected) {
        if (content.length < from + expected.length) return false;
        for (int i = 0; i < expected.length; i++)
            if ((content[from + i] & 0xFF) != expected[i]) return false;
        return true;
    }
}

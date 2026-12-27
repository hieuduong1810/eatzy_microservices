package com.eatzy.auth.domain;

import jakarta.persistence.*;

import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import org.hibernate.annotations.OnDelete;
import org.hibernate.annotations.OnDeleteAction;

import java.time.Instant;

/** A picture somebody sent in. It never changes: a new picture gets a new address. */
@Entity
@Table(
        name = "media_files",
        indexes = @Index(name = "idx_media_owner", columnList = "owner_id,created_at"))
@Getter
@Setter
@NoArgsConstructor
public class MediaFile {
    @Id
    @Column(length = 36)
    private String id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "owner_id")
    @OnDelete(action = OnDeleteAction.SET_NULL)
    private User owner;

    @Column(nullable = false, length = 100)
    private String folder;

    @Column(name = "content_type", nullable = false, length = 32)
    private String contentType;

    @Column(name = "size_bytes", nullable = false)
    private int sizeBytes;

    @Lob
    @Column(nullable = false, columnDefinition = "MEDIUMBLOB")
    private byte[] content;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;
}

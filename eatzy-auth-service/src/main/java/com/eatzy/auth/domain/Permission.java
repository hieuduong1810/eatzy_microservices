package com.eatzy.auth.domain;

import com.eatzy.common.util.SecurityUtils;
import com.fasterxml.jackson.annotation.JsonIgnore;

import jakarta.persistence.*;
import jakarta.validation.constraints.NotBlank;

import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.Instant;
import java.util.List;

@Entity
@Table(
        name = "permissions",
        uniqueConstraints =
                @UniqueConstraint(
                        name = "uk_permission_endpoint",
                        columnNames = {"api_path", "method", "module"}))
@Getter
@Setter
@NoArgsConstructor
public class Permission {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Version @JsonIgnore private Long version;

    @NotBlank(message = "Tên quyền không được để trống")
    private String name;

    @NotBlank(message = "Đường dẫn API không được để trống")
    @Column(name = "api_path")
    private String apiPath;

    @NotBlank(message = "Phương thức không được để trống")
    private String method;

    @NotBlank(message = "Module không được để trống")
    private String module;

    private Instant createdAt;
    private Instant updatedAt;
    private String createdBy;
    private String updatedBy;

    public Permission(String name, String apiPath, String method, String module) {
        this.name = name;
        this.apiPath = apiPath;
        this.method = method;
        this.module = module;
    }

    @ManyToMany(fetch = FetchType.LAZY, mappedBy = "permissions")
    @JsonIgnore
    private List<Role> roles;

    @PrePersist
    public void handleBeforeCreate() {
        this.createdBy =
                SecurityUtils.getCurrentUserLogin().isPresent()
                        ? SecurityUtils.getCurrentUserLogin().get()
                        : "";
        this.createdAt = Instant.now();
    }

    @PreUpdate
    public void handleBeforeUpdate() {
        this.updatedBy =
                SecurityUtils.getCurrentUserLogin().isPresent()
                        ? SecurityUtils.getCurrentUserLogin().get()
                        : "";
        this.updatedAt = Instant.now();
    }
}

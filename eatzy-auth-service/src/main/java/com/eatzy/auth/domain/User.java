package com.eatzy.auth.domain;

import java.time.Instant;
import java.util.List;

import jakarta.persistence.*;

import com.eatzy.common.util.SecurityUtils;
import com.eatzy.common.constant.GenderEnum;
import com.fasterxml.jackson.annotation.JsonIgnore;

import jakarta.validation.constraints.NotBlank;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.DynamicUpdate;

@Entity
// Profile/status updates must not rewrite an unchanged, stale refresh token after rotation/logout.
@DynamicUpdate
@Table(name = "users")
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class User {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    private String name;

    @NotBlank(message = "Enter a password")
    private String password;

    @NotBlank(message = "Enter an email address")
    @jakarta.validation.constraints.Email
    @Column(unique = true, nullable = false)
    private String email;
    private String phoneNumber;
    private Integer age;

    @Enumerated(EnumType.STRING)
    private GenderEnum gender;

    private String address;
    private String avatar;
    private Boolean isActive;
    @JsonIgnore
    private boolean accountBlocked;

    @Column(columnDefinition = "MEDIUMTEXT")
    private String refreshToken;
    @JsonIgnore
    @Column(name="session_id", length=36)
    private String sessionId;

    private Instant createdAt;
    private Instant updatedAt;
    private String createdBy;
    private String updatedBy;

    /** Only for an administrator, see AdminAreas. */
    @JsonIgnore
    @Column(name = "admin_areas")
    private String adminAreas;

    // Role relationship
    @ManyToOne
    @JoinColumn(name = "role_id")
    private Role role;

    // Customer Profile (One-to-One)
    @OneToOne(mappedBy = "user", cascade = CascadeType.ALL, fetch = FetchType.LAZY)
    private CustomerProfile customerProfile;

    // Driver Profile (One-to-One)
    @OneToOne(mappedBy = "user", cascade = CascadeType.ALL, fetch = FetchType.LAZY)
    private DriverProfile driverProfile;


    // Addresses (One-to-Many for customers)
    @OneToMany(mappedBy = "customer")
    @JsonIgnore
    private List<Address> addresses;

    @PrePersist
    public void handleBeforeCreate() {
        this.createdBy = SecurityUtils.getCurrentUserLogin().isPresent()
                ? SecurityUtils.getCurrentUserLogin().get()
                : "";
        this.createdAt = Instant.now();
    }

    @PreUpdate
    public void handleBeforeUpdate() {
        this.updatedBy = SecurityUtils.getCurrentUserLogin().isPresent()
                ? SecurityUtils.getCurrentUserLogin().get()
                : "";
        this.updatedAt = Instant.now();
    }
}

package com.eatzy.auth.service;

import com.eatzy.auth.domain.Permission;
import com.eatzy.auth.domain.Role;
import com.eatzy.auth.domain.User;
import com.eatzy.auth.domain.res.ResLoginDTO;
import com.eatzy.auth.repository.RoleRepository;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Copies the existing wire contract without exposing managed or lazy entities. */
@Service
public class AuthResponseSnapshot {
    private final RoleRepository roles;

    public AuthResponseSnapshot(RoleRepository roles) {
        this.roles = roles;
    }

    @Transactional(readOnly = true)
    public ResLoginDTO.UserLogin create(User user) {
        Role source =
                roles.findWithPermissionsById(user.getRole().getId())
                        .orElseThrow(
                                () ->
                                        new org.springframework.web.server.ResponseStatusException(
                                                org.springframework.http.HttpStatus.UNAUTHORIZED,
                                                "Account role is unavailable"));
        if (!source.isActive())
            throw new org.springframework.web.server.ResponseStatusException(
                    org.springframework.http.HttpStatus.UNAUTHORIZED, "Account role is inactive");
        Role role = new Role();
        role.setId(source.getId());
        role.setName(source.getName());
        role.setDescription(source.getDescription());
        role.setActive(source.isActive());
        role.setCreatedAt(source.getCreatedAt());
        role.setUpdatedAt(source.getUpdatedAt());
        role.setCreatedBy(source.getCreatedBy());
        role.setUpdatedBy(source.getUpdatedBy());
        role.setPermissions(
                source.getPermissions().stream()
                        .map(
                                permission -> {
                                    Permission copy =
                                            new Permission(
                                                    permission.getName(),
                                                    permission.getApiPath(),
                                                    permission.getMethod(),
                                                    permission.getModule());
                                    copy.setId(permission.getId());
                                    copy.setCreatedAt(permission.getCreatedAt());
                                    copy.setUpdatedAt(permission.getUpdatedAt());
                                    copy.setCreatedBy(permission.getCreatedBy());
                                    copy.setUpdatedBy(permission.getUpdatedBy());
                                    return copy;
                                })
                        .toList());
        return new ResLoginDTO().new UserLogin(user.getId(), user.getEmail(), user.getName(), role);
    }
}

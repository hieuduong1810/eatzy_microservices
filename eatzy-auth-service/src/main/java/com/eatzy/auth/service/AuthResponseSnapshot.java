package com.eatzy.auth.service;

import com.eatzy.auth.domain.Permission;
import com.eatzy.auth.domain.Role;
import com.eatzy.auth.domain.User;
import com.eatzy.auth.domain.res.ResLoginDTO;
import com.eatzy.auth.repository.RoleRepository;
import com.eatzy.auth.repository.UserRepository;
import com.eatzy.auth.util.SessionAccessValidator;

import org.springframework.http.HttpStatus;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.JwtException;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

/** Copies the existing wire contract without exposing managed or lazy entities. */
@Service
public class AuthResponseSnapshot {
    private final RoleRepository roles;
    private final UserRepository users;

    public AuthResponseSnapshot(RoleRepository roles, UserRepository users) {
        this.roles = roles;
        this.users = users;
    }

    @Transactional(readOnly = true)
    public ResLoginDTO.UserLogin create(User user) {
        return new ResLoginDTO().new UserLogin(user.getId(), user.getEmail(), user.getName(),
                snapshotRole(user.getRole().getId()), areas(user.getRole().getName(), user.getAdminAreas()));
    }

    /** One database snapshot for account identity and grants; never hydrate credentials or profiles. */
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public ResLoginDTO.UserLogin currentAccount(String email) {
        var authentication = SecurityContextHolder.getContext().getAuthentication();
        if (!(authentication instanceof JwtAuthenticationToken jwt) || !authentication.isAuthenticated()) {
            throw unauthorizedAccount();
        }
        var account = users.accountState(email).orElse(null);
        try {
            // Identity/session may have changed since the security filter validated this JWT.
            SessionAccessValidator.validateAccount(jwt.getToken(), account);
        } catch (JwtException invalidSession) {
            throw unauthorizedAccount();
        }
        return new ResLoginDTO().new UserLogin(account.id(), account.email(), account.name(), snapshotRole(account.roleId()),
                areas(account.roleName(), account.adminAreas()));
    }

    private static java.util.Set<com.eatzy.common.security.AdminArea> areas(String roleName, String stored) {
        return com.eatzy.auth.util.SecurityUtil.authorities(roleName, true).contains("ROLE_ADMIN")
                ? com.eatzy.auth.util.AdminAreas.of(roleName, stored)
                : null;
    }

    private ResponseStatusException unauthorizedAccount() {
        return new ResponseStatusException(HttpStatus.UNAUTHORIZED, "An active account and role are required");
    }

    private Role snapshotRole(Long roleId) {
        Role source =
                roles.findWithPermissionsById(roleId)
                        .orElseThrow(
                                () ->
                                        new ResponseStatusException(
                                                HttpStatus.UNAUTHORIZED,
                                                "Account role is unavailable"));
        if (!source.isActive())
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Account role is inactive");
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
        return role;
    }
}

package com.eatzy.auth.service;

import com.eatzy.auth.domain.Permission;
import com.eatzy.auth.domain.Role;
import com.eatzy.auth.repository.PermissionRepository;
import com.eatzy.auth.repository.RoleRepository;
import com.eatzy.common.dto.ResultPaginationDTO;
import com.eatzy.common.exception.IdInvalidException;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Optional;

@Service
public class RoleService {
    private final RoleRepository roleRepository;
    private final PermissionRepository permissionRepository;
    private final com.eatzy.auth.repository.UserRepository users;

    public RoleService(
            RoleRepository roleRepository,
            PermissionRepository permissionRepository,
            com.eatzy.auth.repository.UserRepository users) {
        this.roleRepository = roleRepository;
        this.permissionRepository = permissionRepository;
        this.users = users;
    }

    public boolean existsByName(String name) {
        return roleRepository.existsByNameIgnoreCase(name);
    }

    public Role getRoleById(Long id) {
        Optional<Role> roleOpt = this.roleRepository.findById(id);
        if (roleOpt.isPresent()) {
            return roleOpt.get();
        }
        return null;
    }

    public Role getRoleByName(String name) {
        return roleRepository.findByNameIgnoreCase(name);
    }

    @org.springframework.transaction.annotation.Transactional(rollbackFor = Exception.class)
    public Role createRole(Role role) {
        if (role.getId() != null)
            throw new IllegalArgumentException("New role must not include an ID");
        if (role.getName() == null || (role.getName().isBlank() || role.getName().length() > 255))
            throw new IllegalArgumentException("Role name is required");
        if (existsByName(role.getName()))
            throw new IllegalArgumentException("Role name already exists");
        if (role.getDescription() != null && role.getDescription().length() > 255)
            throw new IllegalArgumentException("Role description exceeds 255 characters");
        var created = new Role();
        created.setName(role.getName());
        created.setDescription(role.getDescription());
        created.setActive(role.isActive());
        if (role.getPermissions() != null)
            created.setPermissions(resolvePermissions(role.getPermissions()));
        return roleRepository.save(created);
    }

    @org.springframework.transaction.annotation.Transactional(rollbackFor = Exception.class)
    public Role updateRole(Role role) throws IdInvalidException {
        if (role.getId() == null || role.getId() <= 0)
            throw new IdInvalidException("Role ID is required");
        var current = getRoleById(role.getId());
        if (current == null)
            throw new IdInvalidException("Role not found with id: " + role.getId());
        if (role.getName() != null
                && (role.getName().isBlank()
                        || role.getName().length() > 255
                        || roleRepository.existsByNameIgnoreCaseAndIdNot(
                                role.getName(), role.getId())))
            throw new IdInvalidException("Role name is blank or already exists");
        if (role.getDescription() != null && role.getDescription().length() > 255)
            throw new IllegalArgumentException("Role description exceeds 255 characters");
        var permissions =
                role.getPermissions() == null ? null : resolvePermissions(role.getPermissions());
        boolean revoke =
                (role.getName() != null
                                && !java.util.Objects.equals(role.getName(), current.getName()))
                        || role.isActive() != current.isActive();
        if (role.getName() != null) current.setName(role.getName());
        if (role.getDescription() != null) current.setDescription(role.getDescription());
        if (permissions != null) current.setPermissions(permissions);
        current.setActive(role.isActive());
        var saved = roleRepository.save(current);
        if (revoke) users.revokeSessionsForRole(current.getId(), java.time.Instant.now());
        return saved;
    }

    private List<Permission> resolvePermissions(List<Permission> requested) {
        if (requested.size() > 1000)
            throw new IllegalArgumentException("Too many role permissions");
        var ids = new java.util.LinkedHashSet<Long>();
        for (var permission : requested)
            if (permission == null
                    || permission.getId() == null
                    || permission.getId() <= 0
                    || !ids.add(permission.getId()))
                throw new IllegalArgumentException("Invalid or duplicate permission reference");
        if (ids.isEmpty()) return new java.util.ArrayList<>();
        var resolved = permissionRepository.findByIdIn(List.copyOf(ids));
        if (resolved.size() != ids.size())
            throw new IllegalArgumentException("Permission reference does not exist");
        var byId =
                resolved.stream()
                        .collect(
                                java.util.stream.Collectors.toMap(
                                        Permission::getId, java.util.function.Function.identity()));
        return ids.stream()
                .map(byId::get)
                .collect(java.util.stream.Collectors.toCollection(java.util.ArrayList::new));
    }

    public ResultPaginationDTO getAllRoles(Specification<Role> spec, Pageable pageable) {
        Page<Role> page = this.roleRepository.findAll(spec, pageable);
        ResultPaginationDTO result = new ResultPaginationDTO();
        ResultPaginationDTO.Meta meta = new ResultPaginationDTO.Meta();
        meta.setPage(pageable.getPageNumber() + 1);
        meta.setPageSize(pageable.getPageSize());
        meta.setTotal(page.getTotalElements());
        meta.setPages(page.getTotalPages());
        result.setMeta(meta);
        result.setResult(page.getContent());
        return result;
    }

    public void deleteRole(Long id) {
        this.roleRepository.deleteById(id);
    }
}

package com.eatzy.auth.service;

import com.eatzy.auth.domain.Permission;
import com.eatzy.auth.repository.PermissionRepository;
import com.eatzy.common.dto.ResultPaginationDTO;
import com.eatzy.common.exception.IdInvalidException;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;

import java.util.Optional;

@Service
public class PermissionService {
    private final PermissionRepository permissionRepository;

    public PermissionService(PermissionRepository permissionRepository) {
        this.permissionRepository = permissionRepository;
    }

    public Permission getPermissionById(Long id) {
        Optional<Permission> permissionOpt = this.permissionRepository.findById(id);
        if (permissionOpt.isPresent()) {
            return permissionOpt.get();
        }
        return null;
    }

    public boolean checkPermissionExists(Permission permission) {
        return permissionRepository.existsByApiPathAndMethodAndModule(
                permission.getApiPath(), permission.getMethod(), permission.getModule());
    }

    @org.springframework.transaction.annotation.Transactional(rollbackFor = Exception.class)
    public Permission createPermission(Permission permission) {
        if (permission.getId() != null)
            throw new IllegalArgumentException("New permission must not include an ID");
        requireField(permission.getName());
        requireField(permission.getApiPath());
        requireField(permission.getMethod());
        requireField(permission.getModule());
        if (checkPermissionExists(permission))
            throw new IllegalArgumentException("Permission already exists");
        return permissionRepository.save(
                new Permission(
                        permission.getName(),
                        permission.getApiPath(),
                        permission.getMethod(),
                        permission.getModule()));
    }

    @org.springframework.transaction.annotation.Transactional(rollbackFor = Exception.class)
    public Permission updatePermission(Permission permission) throws IdInvalidException {
        if (permission.getId() == null || permission.getId() <= 0)
            throw new IdInvalidException("Permission ID is required");
        var current = getPermissionById(permission.getId());
        if (current == null)
            throw new IdInvalidException("Permission not found with id: " + permission.getId());
        String path =
                permission.getApiPath() == null ? current.getApiPath() : permission.getApiPath();
        String method =
                permission.getMethod() == null ? current.getMethod() : permission.getMethod();
        String module =
                permission.getModule() == null ? current.getModule() : permission.getModule();
        requireField(permission.getName() == null ? current.getName() : permission.getName());
        requireField(path);
        requireField(method);
        requireField(module);
        if (permissionRepository.existsByApiPathAndMethodAndModuleAndIdNot(
                path, method, module, current.getId()))
            throw new IdInvalidException("Permission already exists");
        if (permission.getName() != null) current.setName(permission.getName());
        current.setApiPath(path);
        current.setMethod(method);
        current.setModule(module);
        return permissionRepository.save(current);
    }

    private static void requireField(String value) {
        if (value == null || value.isBlank() || value.length() > 255)
            throw new IllegalArgumentException(
                    "Permission fields must contain 1 to 255 characters");
    }

    public ResultPaginationDTO getAllPermissions(
            Specification<Permission> spec, Pageable pageable) {
        Page<Permission> page = this.permissionRepository.findAll(spec, pageable);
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

    @org.springframework.transaction.annotation.Transactional(rollbackFor = Exception.class)
    public void deletePermission(Long id) {
        Optional<Permission> permissionOpt = this.permissionRepository.findById(id);
        if (permissionOpt.isPresent()) {
            Permission permission = permissionOpt.get();
            if (permission.getRoles() != null) {
                permission
                        .getRoles()
                        .forEach(
                                role -> {
                                    role.getPermissions().remove(permission);
                                });
            }
            this.permissionRepository.deleteById(id);
        }
    }
}

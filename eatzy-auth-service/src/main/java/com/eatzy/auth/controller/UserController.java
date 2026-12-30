package com.eatzy.auth.controller;

import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.security.access.prepost.PreAuthorize;

import com.eatzy.auth.domain.User;
import com.eatzy.auth.domain.res.user.ResUpdateUserDTO;
import com.eatzy.auth.domain.res.user.ResUserDTO;
import com.eatzy.auth.service.UserService;
import com.eatzy.auth.mapper.UserMapper;
import com.eatzy.common.annotation.ApiMessage;
import com.eatzy.common.dto.ResultPaginationDTO;
import com.eatzy.common.exception.IdInvalidException;
import com.turkraft.springfilter.boot.Filter;
import jakarta.validation.Valid;

@RestController
@RequestMapping("/api/v1/users")
public class UserController {

    private final UserService userService;
    private final UserMapper userMapper;
    private final com.eatzy.auth.config.AuthAccess access;

    public UserController(UserService userService, UserMapper userMapper, com.eatzy.auth.config.AuthAccess access) {
        this.access = access;
        this.userService = userService;
        this.userMapper = userMapper;
    }

    @PreAuthorize("!@authAccess.managedRoles().isEmpty()")
    @GetMapping
    @ApiMessage("Get all users")
    public ResponseEntity<ResultPaginationDTO> getAllUsers(
            @Filter Specification<User> spec, Pageable pageable) {
        return ResponseEntity.ok(this.userService.getAllUsers(spec, this.access.managedRoles(), pageable));
    }

    @PreAuthorize("@authAccess.self(#id) or @authAccess.manages(#id) or hasAnyAuthority('AREA_FINANCE', 'AREA_ADMINS') or hasAnyRole('INTERNAL_ORDER', 'INTERNAL_PAYMENT', 'INTERNAL_RESTAURANT', 'INTERNAL_COMMUNICATION', 'INTERNAL_INTERACTION', 'INTERNAL_CART')")
    @GetMapping({"/{id}", "/internal/{id}"})
    @ApiMessage("Get user by id")
    public ResponseEntity<ResUserDTO> getUserById(@PathVariable("id") Long id) throws IdInvalidException {
        User user = this.userService.getUserById(id);
        if (user == null) {
            throw new IdInvalidException("This account does not exist");
        }
        return ResponseEntity.ok(this.userMapper.convertToResUserDTO(user));
    }

    @PreAuthorize("hasAuthority('AREA_ADMINS') or @authAccess.selfEmail(#email) or hasAnyRole('INTERNAL_ORDER', 'INTERNAL_PAYMENT', 'INTERNAL_RESTAURANT', 'INTERNAL_COMMUNICATION', 'INTERNAL_CART', 'INTERNAL_INTERACTION')")
    @GetMapping({"/email/{email}", "/internal/email/{email}"})
    @ApiMessage("Get user by email")
    public ResponseEntity<ResUserDTO> getUserByEmail(@PathVariable("email") String email) throws IdInvalidException {
        User user = this.userService.handleGetUserByUsername(email);
        if (user == null) {
            throw new IdInvalidException("This account does not exist");
        }
        return ResponseEntity.ok(this.userMapper.convertToResUserDTO(user));
    }

    @PreAuthorize("@authAccess.self(#user.id) or @authAccess.manages(#user.id)")
    @PutMapping
    @ApiMessage("Update user")
    public ResponseEntity<ResUpdateUserDTO> updateUser(@RequestBody User user) throws IdInvalidException {
        User existingUser = this.userService.getUserById(user.getId());
        if (existingUser == null) {
            throw new IdInvalidException("This account does not exist");
        }
        User updatedUser = this.userService.handleUpdateUser(user);
        return ResponseEntity.ok(this.userMapper.convertToResUpdateUserDTO(updatedUser));
    }

    @PreAuthorize("@authAccess.manages(#id)")
    @DeleteMapping("/{id}")
    @ApiMessage("Delete user")
    public ResponseEntity<Void> deleteUser(@PathVariable("id") Long id) throws IdInvalidException {
        User user = this.userService.getUserById(id);
        if (user == null) {
            throw new IdInvalidException("This account does not exist");
        }
        this.userService.handleDeleteUser(id);
        return ResponseEntity.ok(null);
    }

    // This endpoint triggers the Observer Pattern -> Kafka event
    @PreAuthorize("@authAccess.manages(#id)")
    @PutMapping("/{id}/active")
    @ApiMessage("Update user active status")
    public ResponseEntity<ResUserDTO> updateUserStatus(
            @PathVariable("id") Long id,
            @RequestParam("isActive") Boolean isActive) throws IdInvalidException {
        User existingUser = this.userService.getUserById(id);
        if (existingUser == null) {
            throw new IdInvalidException("This account does not exist");
        }
        User updatedUser = this.userService.setUserActiveStatus(id, isActive);
        return ResponseEntity.ok(this.userMapper.convertToResUserDTO(updatedUser));
    }

    @PreAuthorize("hasAnyRole('INTERNAL_PAYMENT', 'INTERNAL_ORDER') or hasAuthority('AREA_ADMINS')")
    @GetMapping({"/role/{roleName}", "/internal/role/{roleName}"})
    @ApiMessage("Get first user by role name")
    public ResponseEntity<ResUserDTO> getUserByRoleName(@PathVariable("roleName") String roleName) throws IdInvalidException {
        User user = this.userService.getUserByRoleName(roleName);
        if (user == null) {
            throw new IdInvalidException("There is no account with the role " + roleName);
        }
        return ResponseEntity.ok(this.userMapper.convertToResUserDTO(user));
    }
}

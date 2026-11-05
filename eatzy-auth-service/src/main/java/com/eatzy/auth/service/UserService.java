package com.eatzy.auth.service;

import com.eatzy.auth.domain.Role;
import com.eatzy.auth.domain.User;
import com.eatzy.auth.domain.res.user.ResUserDTO;
import com.eatzy.auth.event.UserStatusLocalEvent;
import com.eatzy.auth.mapper.UserMapper;
import com.eatzy.auth.repository.UserRepository;
import com.eatzy.common.dto.ResultPaginationDTO;

import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.stream.Collectors;

@Service
public class UserService {
    private final UserRepository userRepository;
    private final RoleService roleService;
    private final ApplicationEventPublisher eventPublisher;
    private final UserMapper userMapper;

    public UserService(
            UserRepository userRepository,
            RoleService roleService,
            ApplicationEventPublisher eventPublisher,
            UserMapper userMapper) {
        this.userRepository = userRepository;
        this.roleService = roleService;
        this.eventPublisher = eventPublisher;
        this.userMapper = userMapper;
    }

    @Transactional
    public User handleCreateUser(User user) {
        if (user.getId() != null)
            throw new IllegalArgumentException("Registration must not include an existing user ID");
        if (user.getCustomerProfile() != null
                || user.getDriverProfile() != null
                || user.getAddresses() != null) {
            throw new IllegalArgumentException(
                    "Nested profiles and addresses must use their own endpoints");
        }
        user.setRefreshToken(null);
        user.setSessionId(null);
        user.setCreatedAt(null);
        user.setCreatedBy(null);
        user.setUpdatedAt(null);
        user.setUpdatedBy(null);
        user.setAccountBlocked(false);
        // Set user as inactive until email verification
        user.setIsActive(false);

        // check role
        Role role =
                user.getRole() == null
                        ? this.roleService.getRoleByName("CUSTOMER")
                        : this.roleService.getRoleById(user.getRole().getId());
        if (role == null || !role.isActive() || !"CUSTOMER".equalsIgnoreCase(role.getName())) {
            throw new IllegalArgumentException(
                    "Public registration requires the active CUSTOMER role");
        }
        user.setRole(role);

        User savedUser = this.userRepository.save(user);

        // TODO: Send verification email with OTP
        // EmailVerificationService will be added later

        return savedUser;
    }

    @Transactional
    public void handleDeleteUser(Long id) {
        eventPublisher.publishEvent(new com.eatzy.auth.event.UserDeletionRequested(id));
        this.userRepository.deleteById(id);
    }

    @Transactional
    public User getUserById(Long id) {
        Optional<User> userOpt = this.userRepository.findById(id);
        return userOpt.orElse(null);
    }

    @Transactional
    public ResultPaginationDTO getAllUsers(Specification<User> spec, Pageable pageable) {
        Page<User> page = this.userRepository.findAll(spec, pageable);
        ResultPaginationDTO result = new ResultPaginationDTO();
        ResultPaginationDTO.Meta meta = new ResultPaginationDTO.Meta();
        meta.setPage(pageable.getPageNumber() + 1);
        meta.setPageSize(pageable.getPageSize());
        meta.setTotal(page.getTotalElements());
        meta.setPages(page.getTotalPages());
        result.setMeta(meta);

        List<ResUserDTO> listUser =
                page.getContent().stream()
                        .map(userMapper::convertToResUserDTO)
                        .collect(Collectors.toList());
        result.setResult(listUser);
        return result;
    }

    @Transactional
    public User handleUpdateUser(User user) {
        User currentUser = getUserById(user.getId());
        if (currentUser == null) return null;
        Role requestedRole = null;
        if (user.getRole() != null) {
            var authentication =
                    org.springframework.security.core.context.SecurityContextHolder.getContext()
                            .getAuthentication();
            boolean admin =
                    authentication != null
                            && authentication.getAuthorities().stream()
                                    .anyMatch(a -> "ROLE_ADMIN".equals(a.getAuthority()));
            if (!admin)
                throw new org.springframework.security.access.AccessDeniedException(
                        "Only administrators can change user roles");
            if (user.getRole().getId() == null || user.getRole().getId() <= 0)
                throw new IllegalArgumentException("Role ID is required");
            requestedRole = roleService.getRoleById(user.getRole().getId());
            if (requestedRole == null) throw new IllegalArgumentException("Role does not exist");
        }
        currentUser.setName(user.getName());
        currentUser.setAddress(user.getAddress());
        currentUser.setAge(user.getAge());
        currentUser.setGender(user.getGender());
        currentUser.setPhoneNumber(user.getPhoneNumber());
        if (requestedRole != null) {
            Long previous = currentUser.getRole() == null ? null : currentUser.getRole().getId();
            if (!java.util.Objects.equals(previous, requestedRole.getId())) {
                currentUser.setSessionId(null);
                currentUser.setRefreshToken(null);
            }
            currentUser.setRole(requestedRole);
        }
        return userRepository.save(currentUser);
    }

    public User handleGetUserByUsername(String username) {
        return this.userRepository.findByEmail(username);
    }

    public User getUserByRoleName(String roleName) {
        return this.userRepository.findFirstByRoleName(roleName);
    }

    public boolean checkEmailExists(String email) {
        return this.userRepository.existsByEmail(email);
    }

    @Transactional
    public boolean updateUserToken(String token, String email) {
        // Login/logout update only session state and cannot merge a stale User over deactivation.
        return this.userRepository.replaceRefreshToken(email, token, Instant.now()) == 1;
    }

    @Transactional
    public boolean rotateRefreshToken(Long userId, String expectedToken, String newToken) {
        if (userId == null
                || expectedToken == null
                || newToken == null
                || expectedToken.equals(newToken)) {
            return false;
        }
        // A consumed/revoked token or inactive account must never create another refresh session.
        return this.userRepository.rotateRefreshToken(
                        userId, expectedToken, newToken, Instant.now())
                == 1;
    }

    public User getUserByRefreshTokenAndEmail(String refreshToken, String email) {
        return this.userRepository.findByRefreshTokenAndEmail(refreshToken, email);
    }

    /**
     * Set user active status. Notifies observers (via Spring Events -> Kafka) about the status
     * change.
     */
    @Transactional
    public User setUserActiveStatus(Long userId, Boolean isActive) {
        User user = this.getUserById(userId);
        if (user == null) {
            return null;
        }

        user.setIsActive(isActive);
        user.setAccountBlocked(!Boolean.TRUE.equals(isActive));

        // If changing to inactive, force logout
        if (Boolean.FALSE.equals(isActive)) {
            user.setRefreshToken(null);
            user.setSessionId(null);
        }

        User savedUser = this.userRepository.save(user);

        // Observer Pattern: Subject publishes event to Observers
        String roleName = (savedUser.getRole() != null) ? savedUser.getRole().getName() : "USER";
        this.eventPublisher.publishEvent(
                new UserStatusLocalEvent(
                        this, savedUser.getId(), roleName, isActive, savedUser.getEmail()));

        return savedUser;
    }
}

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
        // check role
        Role role =
                user.getRole() == null
                        ? this.roleService.getRoleByName("CUSTOMER")
                        : this.roleService.getRoleById(user.getRole().getId());
        if (role == null || !role.isActive() || !"CUSTOMER".equalsIgnoreCase(role.getName())) {
            throw new IllegalArgumentException(
                    "Public registration requires the active CUSTOMER role");
        }
        return createInactive(user, role);
    }

    /**
     * An account for somebody who applies as a driver. The role alone lets them send in their
     * documents; going online also takes documents that an administrator approved.
     */
    @Transactional
    public User handleCreateDriver(User user) {
        return createPartner(user, "DRIVER");
    }

    /**
     * An account for somebody who wants to sell on Eatzy. The role alone lets them describe their
     * store; it only opens after an administrator approved it.
     */
    @Transactional
    public User handleCreateRestaurantOwner(User user) {
        return createPartner(user, "RESTAURANT");
    }

    private User createPartner(User user, String roleName) {
        Role role = this.roleService.getRoleByName(roleName);
        if (role == null || !role.isActive())
            throw new IllegalStateException("This registration requires the active " + roleName + " role");
        return createInactive(user, role);
    }

    private User createInactive(User user, Role role) {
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
        user.setRole(role);
        return this.userRepository.save(user);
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

    @Transactional(readOnly = true)
    public ResultPaginationDTO getAllUsers(
            Specification<User> spec, java.util.Set<String> roles, Pageable pageable) {
        Specification<User> among =
                // A main administrator also sees the accounts without a role
                (root, query, cb) ->
                        roles.contains("ADMIN") ? null : root.get("role").get("name").in(roles);
        Page<com.eatzy.auth.domain.res.user.UserPageView> page = this.userRepository.findBy(
                spec == null ? among : among.and(spec),
                query -> query.as(com.eatzy.auth.domain.res.user.UserPageView.class).page(pageable));
        ResultPaginationDTO result = new ResultPaginationDTO();
        ResultPaginationDTO.Meta meta = new ResultPaginationDTO.Meta();
        meta.setPage(pageable.getPageNumber() + 1);
        meta.setPageSize(pageable.getPageSize());
        meta.setTotal(page.getTotalElements());
        meta.setPages(page.getTotalPages());
        result.setMeta(meta);

        List<ResUserDTO> listUser =
                page.getContent().stream()
                        .map(userMapper::fromPage)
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
                                    .anyMatch(a -> "AREA_ADMINS".equals(a.getAuthority()));
            if (!admin)
                throw new org.springframework.security.access.AccessDeniedException(
                        "Only main administrators can change user roles");
            if (user.getRole().getId() == null || user.getRole().getId() <= 0)
                throw new IllegalArgumentException("Role ID is required");
            requestedRole = roleService.getRoleById(user.getRole().getId());
            if (requestedRole == null) throw new IllegalArgumentException("Role does not exist");
            // What an administrator looks after is chosen with the role, and the last one must stay: see AdminService
            if (isAdmin(requestedRole) != isAdmin(currentUser.getRole()))
                throw new IllegalArgumentException("Administrators are added and changed on their own page");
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

    private static boolean isAdmin(Role role) {
        return role != null
                && com.eatzy.auth.util.SecurityUtil.authorities(role.getName(), true).contains("ROLE_ADMIN");
    }

    /** Whitelisted self-profile edits; ownership and credentials never come from the request. */
    @Transactional
    public User updateCurrentPersonalDetails(User patch) throws com.eatzy.common.exception.IdInvalidException {
        String email = com.eatzy.common.util.SecurityUtils.getCurrentUserLogin()
                .orElseThrow(() -> new com.eatzy.common.exception.IdInvalidException("No authenticated user found"));
        User current = userRepository.findLockedByEmail(email)
                .orElseThrow(() -> new com.eatzy.common.exception.IdInvalidException("Current user not found"));
        if (patch.getName() != null) {
            if (patch.getName().isBlank()) throw new com.eatzy.common.exception.IdInvalidException("Name is required");
            current.setName(patch.getName());
        }
        if (patch.getPhoneNumber() != null) current.setPhoneNumber(patch.getPhoneNumber());
        if (patch.getGender() != null) current.setGender(patch.getGender());
        if (patch.getAddress() != null) current.setAddress(patch.getAddress());
        if (patch.getAge() != null) {
            if (patch.getAge() < 0 || patch.getAge() > 150)
                throw new com.eatzy.common.exception.IdInvalidException("Age is not valid");
            current.setAge(patch.getAge());
        }
        if (patch.getAvatar() != null) {
            // An empty value takes the picture away
            String avatar = patch.getAvatar().trim();
            if (!avatar.isEmpty() && (!avatar.matches("https?://\\S+") || avatar.length() > 255))
                throw new com.eatzy.common.exception.IdInvalidException("Avatar is not a valid address");
            current.setAvatar(avatar.isEmpty() ? null : avatar);
        }
        return current;
    }

    public User handleGetUserByUsername(String username) {
        return this.userRepository.findByEmail(username);
    }

    public User getUserByRoleName(String roleName) {
        return this.userRepository.findFirstByRoleNameOrderByIdAsc(roleName);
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

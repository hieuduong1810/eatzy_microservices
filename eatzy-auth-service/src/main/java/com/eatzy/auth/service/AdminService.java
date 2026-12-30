package com.eatzy.auth.service;

import com.eatzy.auth.domain.User;
import com.eatzy.auth.repository.UserRepository;
import com.eatzy.auth.util.AdminAreas;
import com.eatzy.common.exception.IdInvalidException;
import com.eatzy.common.security.AdminArea;
import com.eatzy.common.util.SecurityUtils;

import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * The administrators. Only a main one changes them, and never themselves: so there is always a main administrator left
 * who can sign in.
 */
@Service
public class AdminService {
    private final UserRepository users;
    private final UserService userService;
    private final AccountMaker accounts;

    public AdminService(UserRepository users, UserService userService, AccountMaker accounts) {
        this.users = users;
        this.userService = userService;
        this.accounts = accounts;
    }

    public record NewAdmin(
            String name,
            String email,
            String phoneNumber,
            String password,
            boolean isMain,
            Set<AdminArea> areas) {
        @Override
        public String toString() {
            return "NewAdmin[isMain=" + isMain + ", areas=" + areas + "]";
        }
    }

    /** What is left out stays as it is. */
    public record Change(Boolean isMain, Set<AdminArea> areas, Boolean isActive) {}

    public record Admin(
            Long id,
            String name,
            String email,
            String phoneNumber,
            boolean isMain,
            Set<AdminArea> areas,
            boolean isActive,
            Instant createdAt) {}

    @Transactional(readOnly = true)
    public List<Admin> list() {
        return users.findAdmins().stream().map(AdminService::view).toList();
    }

    @Transactional(rollbackFor = Exception.class)
    public Admin create(NewAdmin request) throws IdInvalidException {
        requireStillMain();
        String areas = access(request.isMain(), request.areas());
        User user =
                accounts.create(
                        "ADMIN",
                        request.name(),
                        request.email(),
                        request.phoneNumber(),
                        request.password(),
                        true);
        user.setAdminAreas(areas);
        return view(users.saveAndFlush(user));
    }

    @Transactional(rollbackFor = Exception.class)
    public Admin change(Long id, Change change) throws IdInvalidException {
        Long actor = requireStillMain();
        if (Objects.equals(actor, id))
            throw new IdInvalidException("You cannot change your own access. Ask another main admin");
        User user =
                users.findById(id)
                        .filter(AdminService::isAdmin)
                        .orElseThrow(() -> new IdInvalidException("This admin was not found"));
        if (change.isMain() != null || change.areas() != null) {
            boolean isMain =
                    change.isMain() == null ? AdminAreas.isMain(user.getAdminAreas()) : change.isMain();
            Set<AdminArea> areas =
                    change.areas() == null
                            ? AdminAreas.of(user.getRole().getName(), user.getAdminAreas())
                            : change.areas();
            user.setAdminAreas(access(isMain, areas));
        }
        if (change.isActive() != null) user = userService.setUserActiveStatus(id, change.isActive());
        return view(users.saveAndFlush(user));
    }

    /**
     * Two main administrators could take each other's access away at the same moment. They wait for each other here, and
     * the second one is no longer a main one.
     */
    private Long requireStillMain() throws IdInvalidException {
        Long actor = SecurityUtils.getCurrentUserId();
        boolean isMain =
                users.lockMainAdmins().stream()
                        .anyMatch(
                                admin ->
                                        Objects.equals(admin.getId(), actor)
                                                && Boolean.TRUE.equals(admin.getIsActive()));
        if (!isMain) throw new AccessDeniedException("Only a main admin can do this");
        return actor;
    }

    private static String access(boolean isMain, Set<AdminArea> areas) throws IdInvalidException {
        if (isMain) return AdminAreas.MAIN;
        var chosen = java.util.EnumSet.noneOf(AdminArea.class);
        if (areas != null) chosen.addAll(areas);
        chosen.remove(AdminArea.ADMINS);
        if (chosen.isEmpty()) throw new IdInvalidException("Choose at least one page for this admin");
        return AdminAreas.store(chosen);
    }

    private static boolean isAdmin(User user) {
        return com.eatzy.auth.util.SecurityUtil.authorities(user.getRole()).contains("ROLE_ADMIN");
    }

    private static Admin view(User user) {
        return new Admin(
                user.getId(),
                user.getName(),
                user.getEmail(),
                user.getPhoneNumber(),
                AdminAreas.isMain(user.getAdminAreas()),
                AdminAreas.of(user.getRole().getName(), user.getAdminAreas()),
                Boolean.TRUE.equals(user.getIsActive()) && !user.isAccountBlocked(),
                user.getCreatedAt());
    }
}

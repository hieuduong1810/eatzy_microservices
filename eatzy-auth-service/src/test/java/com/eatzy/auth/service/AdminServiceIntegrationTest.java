package com.eatzy.auth.service;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

import com.eatzy.auth.domain.Role;
import com.eatzy.auth.domain.User;
import com.eatzy.auth.repository.RoleRepository;
import com.eatzy.auth.repository.UserRepository;
import com.eatzy.common.exception.IdInvalidException;
import com.eatzy.common.security.AdminArea;

import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.*;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.test.context.junit.jupiter.SpringJUnitConfig;

import java.util.*;
import java.util.concurrent.*;

/** Administrators: made and changed by a main one, and never without a main one left. */
@SpringJUnitConfig({RefreshTokenIntegrationTest.TestConfiguration.class, AdminServiceIntegrationTest.Extra.class})
class AdminServiceIntegrationTest {
    @Configuration
    @Import({AdminService.class, AccountMaker.class})
    static class Extra {
        @Bean
        PasswordEncoder encoder() {
            return new BCryptPasswordEncoder(4);
        }
    }

    @Autowired AdminService service;
    @Autowired UserService userService;
    @Autowired RoleService roleService;
    @Autowired UserRepository users;
    @Autowired RoleRepository roles;
    @Autowired PasswordEncoder encoder;
    Role admin, customer;
    User main;

    @BeforeEach
    void setup() {
        admin = role("ADMIN");
        customer = role("CUSTOMER");
        reset(roleService);
        when(roleService.getRoleByName(anyString())).thenAnswer(call -> "ADMIN".equals(call.getArgument(0)) ? admin : customer);
        when(roleService.getRoleById(admin.getId())).thenReturn(admin);
        when(roleService.getRoleById(customer.getId())).thenReturn(customer);
        main = user(admin, "ALL");
        as(main);
    }

    @AfterEach
    void clean() {
        SecurityContextHolder.clearContext();
        users.deleteAll();
        roles.deleteAll();
    }

    Role role(String name) {
        var role = new Role();
        role.setName(name);
        role.setActive(true);
        return roles.saveAndFlush(role);
    }

    User user(Role role, String areas) {
        return users.saveAndFlush(
                User.builder().email(UUID.randomUUID() + "@example.test").name("Synthetic").password("synthetic")
                        .role(role).isActive(true).adminAreas(areas).sessionId("session").refreshToken("refresh").build());
    }

    static void as(User user) {
        var jwt = Jwt.withTokenValue("synthetic").header("alg", "none").subject(user.getEmail())
                .claim("user", Map.of("id", user.getId())).build();
        SecurityContextHolder.getContext().setAuthentication(
                new JwtAuthenticationToken(jwt, List.of(new SimpleGrantedAuthority("ROLE_ADMIN"), new SimpleGrantedAuthority("AREA_ADMINS"))));
    }

    static AdminService.NewAdmin binh(boolean isMain, AdminArea... areas) {
        return new AdminService.NewAdmin("Bình", " binh@example.test ", null, "secret-word", isMain, Set.of(areas));
    }

    static AdminService.Change change(Boolean isMain, Set<AdminArea> areas, Boolean isActive) {
        return new AdminService.Change(isMain, areas, isActive);
    }

    @Test
    void aNewAdministratorSignsInWithTheChosenAreas() throws Exception {
        var made = service.create(binh(false, AdminArea.FINANCE, AdminArea.DRIVERS));
        assertThat(made.areas()).containsExactlyInAnyOrder(AdminArea.DRIVERS, AdminArea.FINANCE);
        assertThat(made.isMain()).isFalse();
        var stored = users.findByEmail("binh@example.test");
        assertThat(stored.getAdminAreas()).isEqualTo("DRIVERS,FINANCE");
        assertThat(PasswordService.canSignIn(stored)).isTrue();
        assertThat(encoder.matches("secret-word", stored.getPassword())).isTrue();
        assertThat(service.list()).extracting(AdminService.Admin::isMain).containsExactly(true, false);
        assertThat(service.create(new AdminService.NewAdmin("An", "an@example.test", null, "secret-word", true, null)).areas())
                .containsExactlyInAnyOrder(AdminArea.values());
    }

    @Test
    void whatIsNotCompleteIsRefused() throws Exception {
        assertThatThrownBy(() -> service.create(binh(false))).hasMessageContaining("at least one page");
        // The administrators belong to a main one, so this alone is nothing
        assertThatThrownBy(() -> service.create(binh(false, AdminArea.ADMINS))).hasMessageContaining("at least one page");
        for (var bad : List.of(
                new AdminService.NewAdmin("", "a@example.test", null, "secret-word", true, null),
                new AdminService.NewAdmin("An", "example.test", null, "secret-word", true, null),
                new AdminService.NewAdmin("An", "a@example.test", null, "short", true, null),
                new AdminService.NewAdmin("An", main.getEmail(), null, "secret-word", true, null)))
            assertThatThrownBy(() -> service.create(bad)).isInstanceOf(IdInvalidException.class);
        assertThat(users.count()).isOne();
    }

    @Test
    void onlyAMainAdministratorDecidesAlsoWhenTheirTokenIsOlderThanTheirAccess() {
        var other = user(admin, "FINANCE");
        as(other);
        assertThatThrownBy(() -> service.create(binh(true))).isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> service.change(main.getId(), change(null, null, false))).isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> service.change(other.getId(), change(true, null, null))).isInstanceOf(AccessDeniedException.class);
    }

    @Test
    void nobodyTakesTheirOwnAccessAway() {
        for (var own : List.of(change(false, Set.of(AdminArea.FINANCE), null), change(null, null, false)))
            assertThatThrownBy(() -> service.change(main.getId(), own)).isInstanceOf(IdInvalidException.class);
        assertThat(users.findById(main.getId()).orElseThrow().getAdminAreas()).isEqualTo("ALL");
    }

    @Test
    void anotherOneIsRaisedLoweredAndLocked() throws Exception {
        var other = user(admin, "FINANCE");
        assertThat(service.change(other.getId(), change(true, null, null)).isMain()).isTrue();
        assertThat(service.change(other.getId(), change(false, Set.of(AdminArea.STORES), null)).areas()).containsExactly(AdminArea.STORES);
        assertThat(service.change(other.getId(), change(null, null, false)).isActive()).isFalse();
        var locked = users.findById(other.getId()).orElseThrow();
        assertThat(locked.isAccountBlocked()).isTrue();
        assertThat(locked.getSessionId()).isNull();
        assertThat(locked.getAdminAreas()).isEqualTo("STORES");
        assertThat(service.change(other.getId(), change(null, null, true)).isActive()).isTrue();
        var buyer = user(customer, null);
        assertThatThrownBy(() -> service.change(buyer.getId(), change(true, null, null))).isInstanceOf(IdInvalidException.class);
    }

    @Test
    void twoWhoLockEachOtherAtOnceLeaveOneMainAdministrator() throws Exception {
        var other = user(admin, "ALL");
        var start = new CountDownLatch(1);
        // Closing a pool by itself takes Java 19
        var pool = Executors.newFixedThreadPool(2);
        try {
            var results = new ArrayList<Future<?>>();
            for (var pair : List.of(List.of(main, other), List.of(other, main)))
                results.add(pool.submit(() -> {
                    as(pair.get(0));
                    start.await();
                    return service.change(pair.get(1).getId(), change(null, null, false));
                }));
            start.countDown();
            int refused = 0;
            for (var result : results)
                try {
                    result.get(20, TimeUnit.SECONDS);
                } catch (ExecutionException failure) {
                    refused++;
                }
            assertThat(refused).isEqualTo(1);
        } finally {
            pool.shutdownNow();
        }
        assertThat(users.findAll().stream().filter(PasswordService::canSignIn).count()).isOne();
    }

    @Test
    void theRoleOfAnAdministratorIsNotChangedAroundThisPage() {
        var buyer = user(customer, null);
        var raised = User.builder().id(buyer.getId()).role(admin).build();
        assertThatThrownBy(() -> userService.handleUpdateUser(raised)).isInstanceOf(IllegalArgumentException.class);
        var lowered = User.builder().id(main.getId()).role(customer).build();
        assertThatThrownBy(() -> userService.handleUpdateUser(lowered)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void theWalletOfThePlatformStaysWithTheFirstAdministrator() {
        user(admin, "ALL");
        assertThat(userService.getUserByRoleName("ADMIN").getId()).isEqualTo(main.getId());
    }
}

package com.eatzy.auth.controller;

import com.eatzy.auth.repository.UserRepository;
import com.eatzy.common.dto.UserDisplay;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.context.junit.jupiter.SpringJUnitConfig;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

@SpringJUnitConfig(UserDisplayAuthorizationTest.Config.class)
class UserDisplayAuthorizationTest {
    @Configuration @EnableMethodSecurity @Import(UserDisplayController.class)
    static class Config {
        @Bean UserRepository users() { return mock(UserRepository.class); }
    }
    @Autowired UserDisplayController controller;
    @Autowired UserRepository users;
    @AfterEach void clear() { SecurityContextHolder.clearContext(); reset(users); }
    void role(String role) {
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(
                "synthetic-service", "unused", List.of(new SimpleGrantedAuthority("ROLE_" + role))));
    }
    @Test void onlyTrustedDisplayConsumersCanBatchReadNames() {
        when(users.findDisplayByIds(Set.of(9L))).thenReturn(List.of(new UserDisplay(9L, "Synthetic")));
        for (String role : List.of("INTERNAL_PAYMENT", "INTERNAL_INTERACTION")) {
            role(role);
            assertThat(controller.display(List.of(9L, 9L))).containsExactly(new UserDisplay(9L, "Synthetic"));
        }
        clearInvocations(users);
        for (String role : List.of("ADMIN", "CUSTOMER", "DRIVER", "RESTAURANT", "INTERNAL_ORDER")) {
            role(role);
            assertThatThrownBy(() -> controller.display(List.of(9L))).isInstanceOf(AccessDeniedException.class);
        }
        verifyNoInteractions(users);
    }
    @Test void paymentCannotRequestUnboundedOrInvalidIds() {
        role("INTERNAL_PAYMENT");
        assertThatThrownBy(() -> controller.display(java.util.Collections.nCopies(101, 9L)))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> controller.display(List.of(-1L))).isInstanceOf(IllegalArgumentException.class);
        assertThat(controller.display(List.of())).isEmpty();
        verifyNoInteractions(users);
    }
}

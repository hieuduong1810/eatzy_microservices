package com.eatzy.order.controller;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

import com.eatzy.order.service.AdminDashboardReader;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.context.annotation.*;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import java.util.List;

class AdminDashboardAuthorizationTest {
    AnnotationConfigApplicationContext context;
    AdminDashboardReader reader;
    AdminDashboardController controller;
    @Configuration
    @EnableMethodSecurity
    @Import(AdminDashboardController.class)
    static class Config {
        @Bean AdminDashboardReader reader(){return mock(AdminDashboardReader.class);}
    }
    @BeforeEach void setup(){
        SecurityContextHolder.clearContext();
        context=new AnnotationConfigApplicationContext(Config.class);
        reader=context.getBean(AdminDashboardReader.class);
        controller=context.getBean(AdminDashboardController.class);
    }
    @AfterEach void cleanup(){SecurityContextHolder.clearContext();context.close();}
    void role(String role){
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(
                "synthetic","unused",authorities(role)));
    }
    @ParameterizedTest @ValueSource(strings={"CUSTOMER","DRIVER","RESTAURANT","INTERNAL_ORDER"})
    void otherRolesCannotReadSystemTotals(String role){
        role(role);
        assertThatThrownBy(controller::read).isInstanceOf(AccessDeniedException.class);
        verifyNoInteractions(reader);
    }
    @Test void anonymousCannotExecuteQueries(){
        assertThatThrownBy(controller::read).isInstanceOf(org.springframework.security.authentication.AuthenticationCredentialsNotFoundException.class);
        verifyNoInteractions(reader);
    }
    @Test void adminCanRead(){role("ADMIN");controller.read();verify(reader).read();}

    /** A main administrator has every area. */
    private static List<SimpleGrantedAuthority> authorities(String role) {
        var names = new java.util.ArrayList<>(List.of("ROLE_" + role));
        if (role.equals("ADMIN"))
            for (var area : com.eatzy.common.security.AdminArea.values()) names.add(area.authority());
        return names.stream().map(SimpleGrantedAuthority::new).toList();
    }
}

package com.eatzy.communication.controller;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.eatzy.common.exception.IdInvalidException;
import com.eatzy.communication.service.NotificationInbox;
import java.util.List;
import org.junit.jupiter.api.*;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;

class NotificationControllerTest {
    NotificationInbox inbox = mock(NotificationInbox.class);
    NotificationController controller = new NotificationController(inbox);

    org.springframework.test.web.servlet.MockMvc http() {
        return org.springframework.test.web.servlet.setup.MockMvcBuilders.standaloneSetup(controller)
                .setControllerAdvice(new com.eatzy.common.config.FormatRestResponse())
                .setMessageConverters(new org.springframework.http.converter.json.MappingJackson2HttpMessageConverter(
                        new com.fasterxml.jackson.databind.ObjectMapper().findAndRegisterModules())).build();
    }

    @AfterEach void clear() { SecurityContextHolder.clearContext(); }
    void authenticate() {
        var jwt = Jwt.withTokenValue("synthetic").header("alg", "RS256").subject("owner@example.test").claim("user", java.util.Map.of("id", 1L)).build();
        SecurityContextHolder.getContext().setAuthentication(new JwtAuthenticationToken(jwt));
    }

    @Test
    void listUsesAuthenticatedUserIdEvenIfCallerSuppliesAnotherIdentity() throws Exception {
        authenticate();
        when(inbox.list(1L, 42L, 20)).thenReturn(new NotificationInbox.Page(List.of(), null, false));
        var mvc = http();
        mvc.perform(get("/api/v1/notifications").param("beforeId", "42").param("size", "20")
                        .param("email", "other@example.test").param("userId", "999"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.items").isEmpty())
                .andExpect(jsonPath("$.data.hasMore").value(false))
                .andExpect(jsonPath("$.statusCode").value(200));
        verify(inbox).list(1L, 42L, 20);
        verifyNoMoreInteractions(inbox);
    }

    @Test
    void markReadUsesBearerUserIdAndReturnsNoContentForMissingOrForeignRecord() throws Exception {
        authenticate();
        var mvc = http();
        mvc.perform(put("/api/v1/notifications/7/read").param("email", "other@example.test"))
                .andExpect(status().isNoContent()).andExpect(content().string(""));
        verify(inbox).markRead(1L, 7L);
    }

    @Test
    void markAllReadOnlyUsesAuthenticatedUserId() throws Exception {
        authenticate();
        http().perform(put("/api/v1/notifications/read-all").param("userId", "999"))
                .andExpect(status().isNoContent()).andExpect(content().string(""));
        verify(inbox).markAllRead(1L);
        verifyNoMoreInteractions(inbox);
    }

    @Test
    void missingIdentityNeverQueriesInbox() {
        assertThatThrownBy(() -> controller.list(null, 50)).isInstanceOf(IdInvalidException.class);
        assertThatThrownBy(() -> controller.read(7)).isInstanceOf(IdInvalidException.class);
        assertThatThrownBy(() -> controller.readAll()).isInstanceOf(IdInvalidException.class);
        verifyNoInteractions(inbox);
    }

    @Test
    void emailOnlyTokenCannotFallBackToEmailOwnership() {
        var jwt = Jwt.withTokenValue("synthetic").header("alg", "RS256").subject("owner@example.test").build();
        SecurityContextHolder.getContext().setAuthentication(new JwtAuthenticationToken(jwt));
        assertThatThrownBy(() -> controller.list(null, 50)).isInstanceOf(IdInvalidException.class);
        assertThatThrownBy(() -> controller.read(7)).isInstanceOf(IdInvalidException.class);
        verifyNoInteractions(inbox);
    }
}

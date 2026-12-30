package com.eatzy.communication.controller;

import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.eatzy.common.exception.IdInvalidException;
import com.eatzy.communication.push.PushApp;
import com.eatzy.communication.push.PushQueue;
import org.assertj.core.api.Assertions;
import org.junit.jupiter.api.*;
import org.springframework.http.MediaType;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

class PushDeviceControllerTest {
    PushQueue queue = mock(PushQueue.class);
    PushDeviceController controller = new PushDeviceController(queue);

    @AfterEach void clear() { SecurityContextHolder.clearContext(); }

    @Test
    void phoneBelongsToWhoeverIsSignedInWhateverTheBodySays() throws Exception {
        var jwt = Jwt.withTokenValue("synthetic").header("alg", "RS256").subject("owner@example.test")
                .claim("user", java.util.Map.of("id", 1L)).build();
        SecurityContextHolder.getContext().setAuthentication(new JwtAuthenticationToken(jwt));
        MockMvcBuilders.standaloneSetup(controller).build()
                .perform(put("/api/v1/notifications/devices").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"app\":\"customer\",\"platform\":\"android\",\"token\":\"synthetic\",\"userId\":999}"))
                .andExpect(status().isNoContent());
        verify(queue).register(1, PushApp.CUSTOMER, "android", "synthetic");
    }

    @Test
    void nobodySignedInRegistersNothing() {
        Assertions.assertThatThrownBy(() -> controller.register(new PushDeviceController.Device("customer", "android", "synthetic")))
                .isInstanceOf(IdInvalidException.class);
        verifyNoInteractions(queue);
    }
}

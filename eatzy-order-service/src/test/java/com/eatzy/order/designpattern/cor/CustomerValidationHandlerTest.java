package com.eatzy.order.designpattern.cor;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

import com.eatzy.order.designpattern.adapter.AuthServiceClient;
import com.eatzy.order.designpattern.context.OrderCreationContext;
import com.eatzy.order.dto.request.ReqOrderDTO;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;

import java.util.Map;

class CustomerValidationHandlerTest {
    private final AuthServiceClient auth = mock(AuthServiceClient.class);
    private final CustomerValidationHandler handler = new CustomerValidationHandler(auth);

    @AfterEach
    void clearSecurityContext() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void rejectsForgedCustomerBeforeAnyRemoteLookup() {
        authenticate(1L);
        assertThatThrownBy(() -> handler.handle(context(2L)))
                .isInstanceOf(AccessDeniedException.class);
        verifyNoInteractions(auth);
    }

    @Test
    void acceptsAuthenticatedCustomersOwnOrder() throws Exception {
        authenticate(1L);
        when(auth.getUserById(1L)).thenReturn(Map.of("id", 1L, "isActive", true));
        OrderCreationContext context = context(1L);
        handler.handle(context);
        assertThat(context.getCustomerData()).containsEntry("id", 1L);
    }

    private void authenticate(Long id) {
        Jwt jwt =
                Jwt.withTokenValue("test-only")
                        .header("alg", "RS256")
                        .claim("user", Map.of("id", id))
                        .build();
        SecurityContextHolder.getContext().setAuthentication(new JwtAuthenticationToken(jwt));
    }

    private OrderCreationContext context(Long customerId) {
        ReqOrderDTO req = new ReqOrderDTO();
        req.setCustomer(new ReqOrderDTO.Customer(customerId));
        return OrderCreationContext.builder().reqOrderDTO(req).build();
    }
}

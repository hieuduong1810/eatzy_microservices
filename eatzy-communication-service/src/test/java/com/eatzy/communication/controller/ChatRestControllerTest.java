package com.eatzy.communication.controller;

import com.eatzy.common.exception.IdInvalidException;
import com.eatzy.common.exception.PermissionException;
import com.eatzy.communication.designpattern.adapter.OrderServiceClient;
import com.eatzy.communication.dto.ChatMessageDTO;
import com.eatzy.communication.service.ChatMessageService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class ChatRestControllerTest {

    @Mock
    private ChatMessageService chatMessageService;
    @Mock
    private OrderServiceClient orderServiceClient;
    @InjectMocks
    private ChatRestController controller;

    private final Map<String, Object> order = Map.of(
            "customer", Map.of("id", 42, "email", "customer@example.test"),
            "driver", Map.of("id", 77, "email", "driver@example.test"));

    @AfterEach
    void clearAuthentication() {
        SecurityContextHolder.clearContext();
    }

    private void authenticate(long id, String email) {
        Jwt jwt = Jwt.withTokenValue("token").header("alg", "RS256")
                .subject(email).claim("user", Map.of("id", id)).build();
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(jwt, "token", List.of()));
    }

    @Test
    void outsiderCannotReadHistoryCountOrChangeReadState() {
        authenticate(99L, "outsider@example.test");
        when(orderServiceClient.getOrderById(1L)).thenReturn(order);

        assertThatThrownBy(() -> controller.getOrderChatHistory(1L, 0, 50)).isInstanceOf(PermissionException.class);
        assertThatThrownBy(() -> controller.getMessageCount(1L)).isInstanceOf(PermissionException.class);
        assertThatThrownBy(() -> controller.getUnreadCount(1L, 99L)).isInstanceOf(PermissionException.class);
        assertThatThrownBy(() -> controller.markAsRead(1L, 99L)).isInstanceOf(PermissionException.class);
        verifyNoInteractions(chatMessageService);
    }

    @Test
    void customerCanReadHistory() throws Exception {
        authenticate(42L, "customer@example.test");
        when(orderServiceClient.getOrderById(1L)).thenReturn(order);
        List<ChatMessageDTO> messages = List.of(new ChatMessageDTO());
        when(chatMessageService.getMessageHistory(1L, 0, 50)).thenReturn(messages);

        assertThat(controller.getOrderChatHistory(1L, 0, 50).getBody()).isSameAs(messages);
    }

    @Test
    void driverCanReadMessageCount() throws Exception {
        authenticate(77L, "driver@example.test");
        when(orderServiceClient.getOrderById(1L)).thenReturn(order);
        when(chatMessageService.getMessageCount(1L)).thenReturn(4L);

        assertThat(controller.getMessageCount(1L).getBody()).isEqualTo(4L);
    }

    @Test
    void participantCannotUseAnotherUsersReadState() {
        authenticate(42L, "customer@example.test");

        assertThatThrownBy(() -> controller.markAsRead(1L, 77L)).isInstanceOf(PermissionException.class);
        assertThatThrownBy(() -> controller.getUnreadCount(1L, 77L)).isInstanceOf(PermissionException.class);
        verifyNoInteractions(orderServiceClient, chatMessageService);
    }

    @Test
    void customerCanMarkOwnMessagesRead() throws Exception {
        authenticate(42L, "customer@example.test");
        when(orderServiceClient.getOrderById(1L)).thenReturn(order);

        controller.markAsRead(1L, 42L);

        verify(chatMessageService).markAsRead(1L, 42L);
    }

    @Test
    void driverCanGetOwnUnreadCount() throws Exception {
        authenticate(77L, "driver@example.test");
        when(orderServiceClient.getOrderById(1L)).thenReturn(order);
        when(chatMessageService.getUnreadCount(1L, 77L)).thenReturn(3L);

        assertThat(controller.getUnreadCount(1L, 77L).getBody()).isEqualTo(3L);
    }

    @Test
    void unavailableOrderServiceDoesNotAllowChatAccess() {
        authenticate(42L, "customer@example.test");
        when(orderServiceClient.getOrderById(1L)).thenThrow(new IllegalStateException("order lookup failed"));

        assertThatThrownBy(() -> controller.getOrderChatHistory(1L, 0, 50))
                .isInstanceOf(IllegalStateException.class);
        verifyNoInteractions(chatMessageService);
    }

    @Test
    void missingOrderDoesNotAllowChatAccess() {
        authenticate(42L, "customer@example.test");
        when(orderServiceClient.getOrderById(1L)).thenReturn(null);

        assertThatThrownBy(() -> controller.getMessageCount(1L)).isInstanceOf(PermissionException.class);
        verifyNoInteractions(chatMessageService);
    }

    @Test
    void identityMustMatchBothTrustedIdAndOrderEmail() {
        authenticate(42L, "another@example.test");
        when(orderServiceClient.getOrderById(1L)).thenReturn(order);

        assertThatThrownBy(() -> controller.getMessageCount(1L)).isInstanceOf(PermissionException.class);
        verifyNoInteractions(chatMessageService);
    }

    @Test
    void noAuthenticationDoesNotQueryOrderOrChat() {
        assertThatThrownBy(() -> controller.getMessageCount(1L)).isInstanceOf(IdInvalidException.class);
        verifyNoInteractions(orderServiceClient, chatMessageService);
    }
}

package com.eatzy.communication.controller;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

import com.eatzy.communication.designpattern.adapter.OrderServiceClient;
import com.eatzy.communication.designpattern.factory.*;
import com.eatzy.communication.dto.ChatMessageDTO;
import com.eatzy.communication.service.*;

import org.junit.jupiter.api.*;

import java.util.Map;

class ChatControllerTest {
    WebSocketService sockets = mock(WebSocketService.class);
    ChatMessageService messages = mock(ChatMessageService.class);
    OrderServiceClient orders = mock(OrderServiceClient.class);
    NotificationFactory factory = mock(NotificationFactory.class);
    com.eatzy.communication.push.PushService push = mock(com.eatzy.communication.push.PushService.class);
    ChatController controller = new ChatController(sockets, messages, orders, factory, push);
    ChatMessageDTO message;

    @BeforeEach
    void setup() {
        message = new ChatMessageDTO();
        message.setMessage("Hello");
        message.setSenderName("Forged name");
        when(orders.getOrderById(10L))
                .thenReturn(
                        Map.of(
                                "orderStatus",
                                "PREPARING",
                                "customer",
                                Map.of("id", 1L, "name", "Server name", "email", "a@example.test"),
                                "driver",
                                Map.of(
                                        "id",
                                        2L,
                                        "name",
                                        "Driver",
                                        "email",
                                        "driver@example.test")));
    }

    @Test
    void storageFailureDoesNotPushAnUnpersistedMessage() {
        doThrow(new IllegalStateException("Redis unavailable")).when(messages).saveMessage(any());
        assertThatThrownBy(() -> controller.handleChatMessage(10L, message, () -> "a@example.test"))
                .isInstanceOf(IllegalStateException.class);
        verifyNoInteractions(sockets, factory, push);
    }

    @Test
    void persistencePrecedesPushAndSenderIdentityComesFromServer() {
        var notification = new ChatNotification();
        when(factory.createChatNotification(
                        anyString(), anyLong(), anyLong(), anyString(), anyString(), anyString()))
                .thenReturn(notification);
        controller.handleChatMessage(10L, message, () -> "a@example.test");
        var sequence = inOrder(messages, sockets);
        sequence.verify(messages).saveMessage(message);
        sequence.verify(sockets).pushNotification(notification);
        assertThat(message.getSenderId()).isEqualTo(1L);
        assertThat(message.getSenderName()).isEqualTo("Server name");
    }

    @Test
    void unrelatedCallerCannotSend() {
        assertThatThrownBy(
                        () ->
                                controller.handleChatMessage(
                                        10L, message, () -> "other@example.test"))
                .isInstanceOf(org.springframework.messaging.MessagingException.class);
        verifyNoInteractions(messages, sockets);
    }

    @Test
    void oversizedInputIsRejectedBeforeAnyLookup() {
        message.setMessage("x".repeat(4001));
        assertThatThrownBy(() -> controller.handleChatMessage(10L, message, () -> "a@example.test"))
                .isInstanceOf(org.springframework.messaging.MessagingException.class);
        verifyNoInteractions(orders, messages, sockets);
    }

    @Test
    void terminalOrderDoesNotReopenDeletedHistory() {
        when(orders.getOrderById(10L)).thenReturn(Map.of("orderStatus", "DELIVERED"));
        assertThatThrownBy(() -> controller.handleChatMessage(10L, message, () -> "a@example.test"))
                .isInstanceOf(org.springframework.messaging.MessagingException.class);
        verifyNoInteractions(messages, sockets);
    }
}

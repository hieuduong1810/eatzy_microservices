package com.eatzy.communication.controller;

import com.eatzy.communication.push.OrderNews;
import com.eatzy.communication.push.PushApp;
import com.eatzy.communication.push.PushService;
import com.eatzy.communication.designpattern.adapter.OrderServiceClient;
import com.eatzy.communication.designpattern.factory.ChatNotification;
import com.eatzy.communication.designpattern.factory.NotificationFactory;
import com.eatzy.communication.dto.ChatMessageDTO;
import com.eatzy.communication.service.ChatMessageService;
import com.eatzy.communication.service.WebSocketService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.messaging.handler.annotation.DestinationVariable;
import org.springframework.messaging.handler.annotation.MessageMapping;
import org.springframework.messaging.handler.annotation.Payload;
import org.springframework.stereotype.Controller;

import java.security.Principal;
import java.time.Instant;
import java.util.Map;

/**
 * Controller for handling WebSocket STOMP chat messages between Driver and
 * Customer.
 */
@Controller
public class ChatController {

    private static final Logger log = LoggerFactory.getLogger(ChatController.class);

    private final WebSocketService webSocketService;
    private final ChatMessageService chatMessageService;
    private final OrderServiceClient orderServiceClient;

    private final NotificationFactory notificationFactory;
    private final PushService push;

    public ChatController(WebSocketService webSocketService, ChatMessageService chatMessageService,
            OrderServiceClient orderServiceClient, NotificationFactory notificationFactory, PushService push) {
        this.webSocketService = webSocketService;
        this.chatMessageService = chatMessageService;
        this.orderServiceClient = orderServiceClient;
        this.notificationFactory = notificationFactory;
        this.push = push;
    }

    @MessageMapping("/chat/{orderId}")
    public void handleChatMessage(@DestinationVariable("orderId") Long orderId, @Payload ChatMessageDTO message,
            Principal principal) {
        String authenticatedEmail = principal != null ? principal.getName() : null;
        if (authenticatedEmail == null)
            return;

        if(message==null || message.getMessage()==null || message.getMessage().isBlank() || message.getMessage().length()>4000)
            throw new org.springframework.messaging.MessagingException("Chat message must contain 1-4000 characters");
        if(message.getMessageType()!=null && !"TEXT".equals(message.getMessageType()))
            throw new org.springframework.messaging.MessagingException("Unsupported chat message type");
        message.setMessageType("TEXT");
        message.setTimestamp(Instant.now());
        message.setOrderId(orderId);

        Map<String, Object> orderMap = orderServiceClient.getOrderById(orderId);
        if(orderMap==null || java.util.Set.of("DELIVERED","REJECTED").contains(java.util.Objects.toString(orderMap.get("orderStatus"),"")))
            throw new org.springframework.messaging.MessagingException("Chat is unavailable for this order");

        // Check auth and determine routing
        String customerEmail = getNestedString(orderMap, "customer", "email");
        String driverEmail = getNestedString(orderMap, "driver", "email");

        boolean isCustomer = customerEmail != null && customerEmail.equals(authenticatedEmail);
        boolean isDriver = driverEmail != null && driverEmail.equals(authenticatedEmail);

        if (!isCustomer && !isDriver) {
            log.warn("Unauthorized chat access attempt for order {}", orderId);
            throw new org.springframework.messaging.MessagingException("Order participant required");
        }

        // Always set sender info from order data (server-side, not trusting client)
        if (isCustomer) {
            message.setSenderId(getNestedLong(orderMap, "customer", "id"));
            message.setRecipientId(getNestedLong(orderMap, "driver", "id"));
            message.setSenderName(getNestedString(orderMap, "customer", "name"));
            message.setSenderType("CUSTOMER");
            // Customer avatar: not yet available in order data, frontend will use placeholder
            message.setSenderAvatar(null);
        } else {
            message.setSenderId(getNestedLong(orderMap, "driver", "id"));
            message.setRecipientId(getNestedLong(orderMap, "customer", "id"));
            message.setSenderName(getNestedString(orderMap, "driver", "name"));
            message.setSenderType("DRIVER");
            // Driver avatar: from driverProfile.profilePhoto, mapped as driver.avatar in order response
            message.setSenderAvatar(getNestedString(orderMap, "driver", "avatar"));
        }

        // Persist before realtime delivery. A storage failure must never be acknowledged as a sent message.
        chatMessageService.saveMessage(message);

        // For a phone on which the app is closed. Before the live delivery, which may fail
        push.tell(message.getRecipientId(), "chat:" + java.util.UUID.randomUUID(), OrderNews.forMessage(
                isCustomer ? PushApp.DRIVER : PushApp.CUSTOMER, orderId, message.getSenderName(), message.getMessage()));

        // Push via Factory
        if (customerEmail != null && message.getSenderType().equals("DRIVER")) {
            // Send to Customer
            ChatNotification notification = notificationFactory.createChatNotification(
                    customerEmail, orderId, message.getSenderId(), message.getSenderName(),
                    message.getSenderType(), message.getMessage());
            webSocketService.pushNotification(notification);
        }

        if (driverEmail != null && message.getSenderType().equals("CUSTOMER")) {
            // Send to Driver
            ChatNotification notification = notificationFactory.createChatNotification(
                    driverEmail, orderId, message.getSenderId(), message.getSenderName(),
                    message.getSenderType(), message.getMessage());
            webSocketService.pushNotification(notification);
        }


    }

    @MessageMapping("/typing/{orderId}")
    public void handleTypingIndicator(@DestinationVariable("orderId") Long orderId, @Payload ChatMessageDTO message,
            Principal principal) {
        String authenticatedEmail = principal != null ? principal.getName() : null;
        if (authenticatedEmail == null)
            return;

        Map<String, Object> orderMap = orderServiceClient.getOrderById(orderId);
        if (orderMap == null)
            return;

        String customerEmail = getNestedString(orderMap, "customer", "email");
        String driverEmail = getNestedString(orderMap, "driver", "email");

        boolean isCustomer = customerEmail != null && customerEmail.equals(authenticatedEmail);
        boolean isDriver = driverEmail != null && driverEmail.equals(authenticatedEmail);

        String targetEmail = null;
        if (isCustomer) {
            targetEmail = driverEmail;
            message.setSenderType("CUSTOMER"); // Ensure correct mapping
        } else if (isDriver) {
            targetEmail = customerEmail;
            message.setSenderType("DRIVER");
        }

        if (targetEmail != null) {
            // Custom destination for typing: /queue/chat/order/{orderId}/typing
            webSocketService.sendToUser(targetEmail, "/queue/chat/order/" + orderId + "/typing", message);
        }
    }

    private String getNestedString(Map<String, Object> map, String keyPath1, String keyPath2) {
        if (!map.containsKey(keyPath1))
            return null;
        Object nested = map.get(keyPath1);
        if (nested instanceof Map) {
            Map<?, ?> nestedMap = (Map<?, ?>) nested;
            if (nestedMap.containsKey(keyPath2)) {
                return (String) nestedMap.get(keyPath2);
            }
        }
        return null;
    }

    @SuppressWarnings("unchecked")
    private Long getNestedLong(Map<String, Object> map, String keyPath1, String keyPath2) {
        Object nested = map.get(keyPath1);
        if (nested instanceof Map) {
            Object val = ((Map<String, Object>) nested).get(keyPath2);
            if (val instanceof Number) return ((Number) val).longValue();
            if (val != null) return Long.parseLong(val.toString());
        }
        return null;
    }
}

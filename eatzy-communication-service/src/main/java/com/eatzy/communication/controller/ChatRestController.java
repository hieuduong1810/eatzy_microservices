package com.eatzy.communication.controller;

import com.eatzy.common.exception.IdInvalidException;
import com.eatzy.common.exception.PermissionException;
import com.eatzy.common.util.SecurityUtils;
import com.eatzy.communication.designpattern.adapter.OrderServiceClient;
import com.eatzy.communication.dto.ChatMessageDTO;
import com.eatzy.communication.service.ChatMessageService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/v1/chat")
public class ChatRestController {

    private static final Logger log = LoggerFactory.getLogger(ChatRestController.class);
    private final ChatMessageService chatMessageService;
    private final OrderServiceClient orderServiceClient;

    public ChatRestController(ChatMessageService chatMessageService, OrderServiceClient orderServiceClient) {
        this.chatMessageService = chatMessageService;
        this.orderServiceClient = orderServiceClient;
    }

    /**
     * Get chat message history for an order
     */
    @GetMapping("/order/{orderId}")
    public ResponseEntity<List<ChatMessageDTO>> getOrderChatHistory(
            @PathVariable("orderId") Long orderId,
            @RequestParam(name = "page", defaultValue = "0") int page,
            @RequestParam(name = "size", defaultValue = "50") int size) throws IdInvalidException, PermissionException {
        
        requireParticipant(orderId);
        List<ChatMessageDTO> messages = chatMessageService.getMessageHistory(orderId, page, size);
        return ResponseEntity.ok(messages);
    }

    /**
     * Get message count for an order
     */
    @GetMapping("/order/{orderId}/count")
    public ResponseEntity<Long> getMessageCount(@PathVariable("orderId") Long orderId) throws IdInvalidException, PermissionException {
        requireParticipant(orderId);
        return ResponseEntity.ok(chatMessageService.getMessageCount(orderId));
    }

    /**
     * Mark all current messages as read for a specific user.
     * Call this when the user opens the chat window.
     */
    @PutMapping("/order/{orderId}/read")
    public ResponseEntity<Void> markAsRead(
            @PathVariable("orderId") Long orderId,
            @RequestParam("userId") Long userId) throws IdInvalidException, PermissionException {
        requireCurrentUser(userId);
        requireParticipant(orderId);
        chatMessageService.markAsRead(orderId, userId);
        return ResponseEntity.ok().build();
    }

    /**
     * Get the number of unread messages for a specific user in an order.
     */
    @GetMapping("/order/{orderId}/unread")
    public ResponseEntity<Long> getUnreadCount(
            @PathVariable("orderId") Long orderId,
            @RequestParam("userId") Long userId) throws IdInvalidException, PermissionException {
        requireCurrentUser(userId);
        requireParticipant(orderId);
        return ResponseEntity.ok(chatMessageService.getUnreadCount(orderId, userId));
    }

    private void requireCurrentUser(Long requestedUserId) throws IdInvalidException, PermissionException {
        if (!SecurityUtils.getCurrentUserId().equals(requestedUserId)) {
            throw new PermissionException("You do not have permission to access another user's chat state");
        }
    }

    private void requireParticipant(Long orderId) throws IdInvalidException, PermissionException {
        Long userId = SecurityUtils.getCurrentUserId();
        String email = SecurityUtils.getCurrentUserLogin()
                .orElseThrow(() -> new PermissionException("Authenticated chat participant required"));
        Map<String, Object> order = orderServiceClient.getOrderById(orderId);
        if (order == null || (!isParticipant(order.get("customer"), userId, email)
                && !isParticipant(order.get("driver"), userId, email))) {
            throw new PermissionException("You do not have permission to access this order's chat");
        }
    }

    private boolean isParticipant(Object participant, Long userId, String email) {
        return participant instanceof Map<?, ?> user
                && userId.toString().equals(String.valueOf(user.get("id")))
                && email.equals(user.get("email"));
    }
}

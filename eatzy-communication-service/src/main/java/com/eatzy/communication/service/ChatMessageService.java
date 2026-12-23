package com.eatzy.communication.service;

import com.eatzy.communication.dto.ChatMessageDTO;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;

/**
 * Business logic service for chat messages.
 * Uses ONLY Redis for in-memory persistence.
 * Note: chat history will be automatically deleted when order is delivered.
 */
@Service
public class ChatMessageService {

    private static final Logger log = LoggerFactory.getLogger(ChatMessageService.class);

    private final RedisChatService redisChatService;

    public ChatMessageService(RedisChatService redisChatService) {
        this.redisChatService = redisChatService;
    }

    public void saveMessage(ChatMessageDTO dto) {redisChatService.cacheMessage(dto);}
    public List<ChatMessageDTO> getMessageHistory(Long orderId,int page,int size) {return redisChatService.getCachedMessages(orderId,page,size);}

    public Long getMessageCount(Long orderId) {
        return redisChatService.getMessageCount(orderId);
    }

    public void markAsRead(Long orderId, Long userId) {
        redisChatService.markAsRead(orderId, userId);
    }

    public long getUnreadCount(Long orderId, Long userId) {
        return redisChatService.getUnreadCount(orderId, userId);
    }
}

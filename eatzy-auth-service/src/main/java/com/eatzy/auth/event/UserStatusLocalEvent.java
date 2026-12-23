package com.eatzy.auth.event;

import org.springframework.context.ApplicationEvent;

import lombok.Getter;

@Getter
public class UserStatusLocalEvent extends ApplicationEvent {
    
    private final Long userId;
    private final String role;
    private final Boolean isActive;
    private final String email;

    public UserStatusLocalEvent(Object source, Long userId, String role, Boolean isActive) {
        this(source, userId, role, isActive, null);
    }

    public UserStatusLocalEvent(Object source, Long userId, String role, Boolean isActive, String email) {
        super(source);
        this.userId = userId;
        this.role = role;
        this.isActive = isActive;
        this.email = email;
    }
}

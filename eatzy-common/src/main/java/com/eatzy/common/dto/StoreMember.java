package com.eatzy.common.dto;

import com.eatzy.common.security.StoreRole;

/** Somebody who works for a store, as another service sees them. */
public record StoreMember(Long userId, StoreRole role) {}

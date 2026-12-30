package com.eatzy.common.dto;

import com.eatzy.common.security.StoreRight;
import com.eatzy.common.security.StoreRole;

import java.util.Set;

/** The store somebody works for, and what they can do there. */
public record StoreAccess(Long restaurantId, StoreRole role, Set<StoreRight> rights) {
    public static StoreAccess of(Long restaurantId, StoreRole role) {
        return new StoreAccess(restaurantId, role, role.rights());
    }

    public boolean may(Long store, StoreRight right) {
        return store != null && store.equals(restaurantId) && rights != null && rights.contains(right);
    }
}

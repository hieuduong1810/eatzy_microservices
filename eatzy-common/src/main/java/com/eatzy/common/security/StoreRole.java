package com.eatzy.common.security;

import java.util.EnumSet;
import java.util.Set;

/** The place somebody has in a store, and what comes with it. */
public enum StoreRole {
    OWNER(EnumSet.allOf(StoreRight.class)),
    MANAGER(EnumSet.complementOf(EnumSet.of(StoreRight.USE_WALLET, StoreRight.MANAGE_STAFF))),
    CASHIER(
            EnumSet.of(
                    StoreRight.VIEW_ORDERS,
                    StoreRight.HANDLE_ORDERS,
                    StoreRight.MARK_READY,
                    StoreRight.SET_AVAILABILITY)),
    KITCHEN(
            EnumSet.of(
                    StoreRight.VIEW_ORDERS,
                    StoreRight.MARK_READY,
                    StoreRight.SET_AVAILABILITY,
                    StoreRight.MANAGE_STOCK));

    private final Set<StoreRight> rights;

    StoreRole(Set<StoreRight> rights) {
        this.rights = java.util.Collections.unmodifiableSet(rights);
    }

    public Set<StoreRight> rights() {
        return rights;
    }

    public boolean may(StoreRight right) {
        return rights.contains(right);
    }
}

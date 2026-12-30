package com.eatzy.common.security;

import static com.eatzy.common.security.StoreRight.*;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

import java.util.Set;

/** The apps hide what is not here; the services refuse it. */
class StoreRoleTest {
    @Test
    void theOwnerCanDoEverything() {
        assertThat(StoreRole.OWNER.rights()).containsExactlyInAnyOrder(StoreRight.values());
    }

    @Test
    void theManagerRunsTheStoreButNotItsMoneyAndPeople() {
        assertThat(StoreRole.MANAGER.rights())
                .containsExactlyInAnyOrder(
                        VIEW_ORDERS, HANDLE_ORDERS, MARK_READY, SET_AVAILABILITY, EDIT_MENU, MANAGE_STOCK,
                        MANAGE_SHIFTS, MANAGE_STORE, VIEW_INSIGHTS);
    }

    @Test
    void theCashierHandlesOrdersOnly() {
        assertThat(StoreRole.CASHIER.rights())
                .isEqualTo(Set.of(VIEW_ORDERS, HANDLE_ORDERS, MARK_READY, SET_AVAILABILITY));
    }

    @Test
    void theKitchenCooksAndLooksAfterTheStock() {
        assertThat(StoreRole.KITCHEN.rights())
                .isEqualTo(Set.of(VIEW_ORDERS, MARK_READY, SET_AVAILABILITY, MANAGE_STOCK));
    }
}

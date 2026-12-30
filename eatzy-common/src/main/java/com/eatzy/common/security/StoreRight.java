package com.eatzy.common.security;

/** What somebody can do for a store. The apps read these names. */
public enum StoreRight {
    /** See the orders and the history. */
    VIEW_ORDERS,
    /** Accept and decline orders, and call a driver. */
    HANDLE_ORDERS,
    MARK_READY,
    /** Set how many portions are left, also to none. */
    SET_AVAILABILITY,
    /** Dishes, categories, options and prices. */
    EDIT_MENU,
    /** Ingredients, recipes and suppliers. */
    MANAGE_STOCK,
    /** Shifts, opening hours and closed days. */
    MANAGE_SHIFTS,
    /** The store itself: its details, and whether it is open. */
    MANAGE_STORE,
    /** Reports, reviews and the advisor. */
    VIEW_INSIGHTS,
    USE_WALLET,
    MANAGE_STAFF
}

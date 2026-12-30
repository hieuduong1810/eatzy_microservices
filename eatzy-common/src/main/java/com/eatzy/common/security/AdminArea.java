package com.eatzy.common.security;

/** A part of the administration. A main administrator has them all, others the ones they were given. */
public enum AdminArea {
    OVERVIEW,
    STORES,
    DRIVERS,
    CUSTOMERS,
    FINANCE,
    PROMOTIONS,
    SETTINGS,
    /** The administrators themselves: only for a main one. */
    ADMINS;

    /** For `hasAuthority(...)`; an account has it only together with the role ADMIN. */
    public String authority() {
        return "AREA_" + name();
    }
}

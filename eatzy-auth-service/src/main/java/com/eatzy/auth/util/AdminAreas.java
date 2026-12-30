package com.eatzy.auth.util;

import com.eatzy.common.security.AdminArea;

import java.util.Collection;
import java.util.EnumSet;
import java.util.Set;
import java.util.stream.Collectors;

/** How the areas of an administrator are kept in `users.admin_areas`. */
public final class AdminAreas {
    /** A main administrator, also for areas that come later. */
    public static final String MAIN = "ALL";

    private AdminAreas() {}

    public static boolean isMain(String stored) {
        return MAIN.equals(stored);
    }

    public static Set<AdminArea> of(String roleName, String stored) {
        if (!SecurityUtil.authorities(roleName, true).contains("ROLE_ADMIN") || stored == null)
            return Set.of();
        if (isMain(stored)) return EnumSet.allOf(AdminArea.class);
        var names = Set.of(stored.split(","));
        var areas = EnumSet.noneOf(AdminArea.class);
        for (AdminArea area : AdminArea.values())
            if (area != AdminArea.ADMINS && names.contains(area.name())) areas.add(area);
        return areas;
    }

    public static String store(Collection<AdminArea> areas) {
        return areas.stream().distinct().sorted().map(AdminArea::name).collect(Collectors.joining(","));
    }
}

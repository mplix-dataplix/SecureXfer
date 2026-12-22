package com.example.my_drive.model;

import java.util.Locale;
import java.util.Set;

/** One row of the roles table. What a role may do lives in role_permissions (see Permission). */
public record Role(long id, String name) {

    public static final String USER = "USER";
    public static final String ADMIN = "ADMIN";
    /** Always keeps MANAGE_ROLES, so nobody can lock everyone out of the Roles screen. */
    public static final String SUPER_ADMIN = "SUPER_ADMIN";

    /** The authority that carries a person's area for the whole session, e.g. AREA_superadmin. */
    public static final String AREA_AUTHORITY = "AREA_";

    private static final Set<String> BUILT_IN = Set.of(USER, ADMIN, SUPER_ADMIN);

    /** Words the site already uses as the first part of an address, so no role may use them as its area. */
    private static final Set<String> RESERVED_AREAS = Set.of("login", "logout", "css", "js", "img", "error", "dashboard");

    /** Built-in roles can't be deleted. */
    public static boolean isBuiltIn(String name) {
        return BUILT_IN.contains(name);
    }

    /** The first part of this role's addresses: SUPER_ADMIN gives "superadmin", USER gives "user". */
    public static String areaOf(String roleName) {
        return roleName.toLowerCase(Locale.ROOT).replace("_", "");
    }

    public static boolean isReservedArea(String area) {
        return RESERVED_AREAS.contains(area);
    }
}

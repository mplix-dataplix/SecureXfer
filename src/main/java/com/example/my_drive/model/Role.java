package com.example.my_drive.model;

import java.util.Set;

/** One row of the roles table. */
public record Role(long id, String name) {

    /** The only place that says which roles get the admin side. */
    private static final Set<String> ADMIN_ROLES = Set.of("ADMIN", "SUPER_ADMIN");

    public static final String ADMIN_ACCESS = "ADMIN_ACCESS";
    public static final String USER_ACCESS = "USER_ACCESS";

    public static boolean isAdminRole(String name) {
        return ADMIN_ROLES.contains(name);
    }
}
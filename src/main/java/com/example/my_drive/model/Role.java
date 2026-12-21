package com.example.my_drive.model;

import java.util.Set;

public record Role(long id, String name) {

    public static final String USER = "USER";
    public static final String ADMIN = "ADMIN";
    
    public static final String SUPER_ADMIN = "SUPER_ADMIN";

    private static final Set<String> BUILT_IN = Set.of(USER, ADMIN, SUPER_ADMIN);

    public static boolean isBuiltIn(String name) {
        return BUILT_IN.contains(name);
    }
}

package com.example.my_drive.controller;

import com.example.my_drive.model.Role;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;

/**
 * The first part of every address: /{area}/{feature}. The area comes from the signed-in person's main role
 * (the one with the most permissions), for example SUPER_ADMIN gives /superadmin/drive and USER gives /user/drive.
 * It is worked out once at sign-in and kept in the session as the authority AREA_superadmin.
 */
public final class Area {

    private static final String FALLBACK = "user";

    private Area() {
    }

    /** "superadmin" */
    public static String of(Authentication authentication) {
        if (authentication != null) {
            for (GrantedAuthority authority : authentication.getAuthorities()) {
                String name = authority.getAuthority();
                if (name.startsWith(Role.AREA_AUTHORITY)) {
                    return name.substring(Role.AREA_AUTHORITY.length());
                }
            }
        }
        return FALLBACK;
    }

    /** "/superadmin": put this in front of a feature, as in Area.base(auth) + "/drive". */
    public static String base(Authentication authentication) {
        return "/" + of(authentication);
    }

    /** The same, for whoever is making the current request. */
    public static String base() {
        return base(SecurityContextHolder.getContext().getAuthentication());
    }
}

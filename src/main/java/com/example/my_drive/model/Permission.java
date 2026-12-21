package com.example.my_drive.model;

import java.util.EnumSet;
import java.util.Set;

public enum Permission {

    VIEW_ADMIN_DASHBOARD("Admin dashboard", "See the system-wide dashboard instead of the personal one."),
    USE_AUTO_FOLDER("Auto folder", "Get the auto folder in My Drive."),
    VIEW_UPLOAD_HISTORY("Upload history", "See the upload history of every user."),
    VIEW_SHARE_REPORTS("Share reports", "See every share on the system."),
    MANAGE_USERS("Manage users", "Add, edit, lock, unlock and delete accounts."),
    RESET_PASSWORDS("Reset passwords", "Set a new password for another account."),
    MANAGE_ROLES("Manage roles", "Create roles and choose what each role can do.");

    private final String label;
    private final String description;

    Permission(String label, String description) {
        this.label = label;
        this.description = description;
    }

    public String getLabel() { return label; }
    public String getDescription() { return description; }

    public static Permission parse(String name) {
        if (name == null) return null;
        try {
            return valueOf(name.trim());
        } catch (IllegalArgumentException unknown) {
            return null;
        }
    }


    public static Set<Permission> parseAll(String csv) {
        Set<Permission> result = EnumSet.noneOf(Permission.class);
        if (csv != null) {
            for (String part : csv.split(",")) {
                Permission p = parse(part);
                if (p != null) result.add(p);
            }
        }
        return result;
    }
}

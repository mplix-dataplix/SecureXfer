package com.example.my_drive.model;

import java.util.EnumSet;
import java.util.Set;

/**
 * Everything a role can be allowed to do. Features check these, never role names.
 * The name of a permission is also the authority Spring Security sees.
 * The dashboard, My Drive and Profile are for everyone and need no permission.
 *
 * To protect a new feature: add a line here and guard the feature with it. Roles are then given
 * the permission from the Roles screen, with no other code change.
 */
public enum Permission {

    VIEW_ADMIN_DASHBOARD("Admin dashboard", "See the system-wide dashboard instead of the personal one."),
    VIEW_DASHBOARD_WIDGETS("Dashboard widgets", "See product information and live system cards on the admin dashboard. "),
    EDIT_DASHBOARD("Edit dashboard", "Show, hide, move and resize dashboard widgets and save the layout."),
    USE_AUTO_FOLDER("Auto folder", "Get the auto folder in My Drive."),
    VIEW_UPLOAD_HISTORY("Upload history", "See the upload history of every user."),
    VIEW_SHARE_REPORTS("Share reports", "See every share on the system."),
    MANAGE_USERS("Manage users", "Add, edit, lock, unlock and delete accounts."),
    RESET_PASSWORDS("Reset passwords", "Set a new password for another account."),
    MANAGE_ROLES("Manage roles", "Create roles and choose what each role can do."),
    MANAGE_NETWORK("Network", "Change the server's IP address, gateway, DNS and routes."),
    MANAGE_TIME("Date and time", "Set NTP servers, timezone and system time."),
    MANAGE_SYSLOG("Syslog", "Forward the application log to a syslog server.");

    private final String label;
    private final String description;

    Permission(String label, String description) {
        this.label = label;
        this.description = description;
    }

    public String getLabel() { return label; }
    public String getDescription() { return description; }

    /** The permission with this name, or null if there is none. */
    public static Permission parse(String name) {
        if (name == null) return null;
        try {
            return valueOf(name.trim());
        } catch (IllegalArgumentException unknown) {
            return null;
        }
    }

    /** "A,B,C" as read from the database; names that no longer exist in the code are ignored. */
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
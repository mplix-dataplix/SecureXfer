
package com.example.my_drive.model;

import java.util.List;

public class RoleRow {

    private final String name;
    private final List<Permission> permissions;
    private final int users;
    private final boolean builtIn;

    public RoleRow(String name, List<Permission> permissions, int users, boolean builtIn) {
        this.name = name;
        this.permissions = permissions;
        this.users = users;
        this.builtIn = builtIn;
    }

    public String getName() { return name; }
    public List<Permission> getPermissions() { return permissions; }
    public int getUsers() { return users; }
    public boolean isBuiltIn() { return builtIn; }
    /** Only a role of your own that nobody holds can be deleted. */
    public boolean isDeletable() { return !builtIn && users == 0; }
}

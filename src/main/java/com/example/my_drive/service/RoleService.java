package com.example.my_drive.service;

import com.example.my_drive.dao.RoleDAO;
import com.example.my_drive.dao.UserDAO;
import com.example.my_drive.model.Permission;
import com.example.my_drive.model.Role;
import com.example.my_drive.model.RoleRow;
import com.example.my_drive.model.User;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Creating roles and choosing what each one may do (the Roles screen).
 * Rule of thumb: nobody can hand out, or change, more access than they have themselves.
 */
@Service
public class RoleService {

    private static final Pattern NAME = Pattern.compile("[A-Z][A-Z0-9_]{1,19}");   // the roles.name column holds 20 characters
    private static final String TOO_HIGH = "That role allows more than your own access does, so you can't change it.";

    private final RoleDAO roleDAO;
    private final UserDAO userDAO;
    private final UserService userService;

    public RoleService(RoleDAO roleDAO, UserDAO userDAO, UserService userService) {
        this.roleDAO = roleDAO;
        this.userDAO = userDAO;
        this.userService = userService;
    }

    /** "supervisor team" becomes SUPERVISOR_TEAM. */
    public static String normalize(String raw) {
        return raw == null ? "" : raw.trim().toUpperCase(Locale.ROOT).replace(' ', '_');
    }

    public List<RoleRow> rows() {
        Map<String, Integer> counts = roleDAO.userCounts();
        List<RoleRow> rows = new ArrayList<>();
        roleDAO.permissionsByRole().forEach((name, permissions) ->
                rows.add(new RoleRow(name, List.copyOf(permissions), counts.getOrDefault(name, 0), Role.isBuiltIn(name))));
        return rows;
    }

    /** What the role may do now, or null if there is no such role. */
    public Set<Permission> permissionsOf(String roleName) {
        return roleDAO.permissionsByRole().get(roleName);
    }

    /** True when the person holds every permission the role has, so they may change it. */
    public boolean canEdit(String actorId, String roleName) {
        User actor = userDAO.findById(actorId);
        Set<Permission> current = permissionsOf(roleName);
        return actor != null && current != null && actor.getPermissions().containsAll(current);
    }

    /** A new role starts with no extra permissions. Returns an error message, or null on success. */
    public String create(String rawName) {
        String name = normalize(rawName);
        if (!NAME.matcher(name).matches())
            return "Role name: 2-20 characters, letters, numbers and underscores, starting with a letter.";
        String area = Role.areaOf(name);                      // the role's addresses start with /<area>/
        if (Role.isReservedArea(area))
            return "That name is used by the site's own addresses. Choose another.";
        for (Role existing : roleDAO.findAll()) {
            if (Role.areaOf(existing.name()).equals(area))
                return "That is too close to " + existing.name() + ": both would use the address /" + area + "/.";
        }
        try {
            roleDAO.create(name);
            return null;
        } catch (DuplicateKeyException duplicate) {
            return "That role already exists.";
        } catch (DataIntegrityViolationException other) {
            return "The role could not be saved. Check the database set-up (see the migration file).";
        }
    }

    /** Saves what the role may do. Returns an error message, or null on success. */
    public String savePermissions(String actorId, String roleName, List<String> chosen) {
        User actor = userDAO.findById(actorId);
        if (actor == null)
            return "Unknown account.";
        Set<Permission> current = permissionsOf(roleName);
        if (current == null)
            return "That role no longer exists.";
        if (!actor.getPermissions().containsAll(current))
            return TOO_HIGH;

        Set<Permission> wanted = EnumSet.noneOf(Permission.class);
        if (chosen != null) {
            for (String name : chosen) {
                Permission p = Permission.parse(name);
                if (p == null)
                    return "Unknown permission.";
                wanted.add(p);
            }
        }
        if (Role.SUPER_ADMIN.equals(roleName))
            wanted.add(Permission.MANAGE_ROLES);                  // never lock everyone out of this screen

        Set<Permission> added = new HashSet<>(wanted);
        added.removeAll(current);
        if (!actor.getPermissions().containsAll(added))
            return "You can only give permissions that you have yourself.";

        roleDAO.setPermissions(roleName, wanted);
        for (String username : roleDAO.findUsernames(roleName)) {
            if (!username.equals(actor.getUsername()))
                userService.endSessions(username);                // they sign in again with the new access
        }
        return null;
    }

    /** Deletes a role of your own that nobody holds. Returns an error message, or null on success. */
    public String delete(String actorId, String roleName) {
        if (Role.isBuiltIn(roleName))
            return "Built-in roles can't be deleted.";
        if (permissionsOf(roleName) == null)
            return "That role no longer exists.";
        if (!canEdit(actorId, roleName))
            return TOO_HIGH;
        int users = roleDAO.userCounts().getOrDefault(roleName, 0);
        if (users > 0)
            return users + (users == 1 ? " account still has" : " accounts still have")
                    + " this role. Give them another role first.";
        try {
            roleDAO.delete(roleName);
            return null;
        } catch (DataIntegrityViolationException inUse) {
            return "That role is still in use.";
        }
    }
}

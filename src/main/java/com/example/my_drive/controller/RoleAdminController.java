package com.example.my_drive.controller;

import com.example.my_drive.model.Permission;
import com.example.my_drive.model.Role;
import com.example.my_drive.model.User;
import com.example.my_drive.service.RoleService;
import com.example.my_drive.service.UserService;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.util.Collection;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

/** Create roles and choose what each one may do. SecurityConfig requires MANAGE_ROLES for /{area}/roles/**. */
@Controller
@RequestMapping("/{area}/roles")
public class RoleAdminController {

    private final RoleService roleService;
    private final UserService userService;

    public RoleAdminController(RoleService roleService, UserService userService) {
        this.roleService = roleService;
        this.userService = userService;
    }

    @GetMapping
    public String list(Model model) {
        model.addAttribute("rows", roleService.rows());
        return "admin-roles";
    }

    @PostMapping
    public String create(@RequestParam(defaultValue = "") String name, Model model, RedirectAttributes redirect) {
        String error = roleService.create(name);
        if (error != null) {
            model.addAttribute("error", error);
            model.addAttribute("formName", name);
            model.addAttribute("rows", roleService.rows());
            return "admin-roles";
        }
        redirect.addFlashAttribute("notice", "Role created. Choose what it can do.");
        return "redirect:" + Area.base() + "/roles/" + RoleService.normalize(name);
    }

    @GetMapping("/{name}")
    public String edit(Authentication authentication, @PathVariable String name,
                       Model model, RedirectAttributes redirect) {
        Set<Permission> current = roleService.permissionsOf(name);
        if (current == null) {
            return backToRoles(redirect, "That role no longer exists.", null);
        }
        showEditForm(model, authentication, name, names(current));
        return "admin-role-edit";
    }

    @PostMapping("/{name}")
    public String save(Authentication authentication, @PathVariable String name,
                       @RequestParam(required = false) List<String> permissions,
                       Model model, RedirectAttributes redirect) {
        String error = roleService.savePermissions(currentUser(authentication).getUserId(), name, permissions);
        if (error == null) {
            return backToRoles(redirect, null, "Saved. People with " + name + " sign in again to get the change.");
        }
        if (roleService.permissionsOf(name) == null) {
            return backToRoles(redirect, error, null);
        }
        model.addAttribute("error", error);
        showEditForm(model, authentication, name, permissions == null ? List.of() : permissions);
        return "admin-role-edit";
    }

    @PostMapping("/{name}/delete")
    public String delete(Authentication authentication, @PathVariable String name, RedirectAttributes redirect) {
        String error = roleService.delete(currentUser(authentication).getUserId(), name);
        return backToRoles(redirect, error, "Deleted " + name + ".");
    }

    private void showEditForm(Model model, Authentication authentication, String name, Collection<String> chosen) {
        User me = currentUser(authentication);
        model.addAttribute("roleName", name);
        model.addAttribute("chosen", Set.copyOf(chosen));
        model.addAttribute("permissionOptions", Permission.values());
        model.addAttribute("mine", names(me.getPermissions()));           // you can only give what you have
        model.addAttribute("editable", roleService.canEdit(me.getUserId(), name));
        model.addAttribute("builtIn", Role.isBuiltIn(name));
        model.addAttribute("superRole", Role.SUPER_ADMIN.equals(name));   // keeps Manage roles, always
    }

    private static Set<String> names(Collection<Permission> permissions) {
        return permissions.stream().map(Permission::name).collect(Collectors.toSet());
    }

    private static String backToRoles(RedirectAttributes redirect, String error, String notice) {
        redirect.addFlashAttribute(error != null ? "error" : "notice", error != null ? error : notice);
        return "redirect:" + Area.base() + "/roles";
    }

    private User currentUser(Authentication authentication) {
        return userService.findByUsername(authentication.getName());
    }
}

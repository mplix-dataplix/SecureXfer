package com.example.my_drive.controller;

import com.example.my_drive.model.Role;
import com.example.my_drive.model.User;
import com.example.my_drive.model.UserSettingsForm;
import com.example.my_drive.service.DashboardService;
import com.example.my_drive.service.UserService;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

@Controller
@RequestMapping("/admin")
public class AdminController {

    private final UserService userService;

    private final DashboardService dashboardService;

    public AdminController(UserService userService, DashboardService dashboardService) {
        this.userService = userService;
        this.dashboardService = dashboardService;
    }

    /** Runs before every handler in this controller. */
    @ModelAttribute
    public void requireAdmin(Authentication authentication) {
        User current = userService.findByUsername(authentication.getName());
        if (current == null || current.getRole() != Role.ADMIN) {
            throw new AccessDeniedException("Admin role required");
        }
    }

    @GetMapping("/dashboard")
    public String dashboard(Authentication authentication, Model model) {
        model.addAttribute("stats", dashboardService.statsFor(currentUserId(authentication)));
        return "admin-dashboard";
    }

    /* ------------------------------------------------ Accounts > Add user */

    @GetMapping("/accounts")
    public String accounts() {
        return "admin-accounts";
    }

    @PostMapping("/accounts")
    public String createUser(@RequestParam(defaultValue = "") String username,
                             @RequestParam(defaultValue = "") String password,
                             @RequestParam(defaultValue = "") String confirmPassword,
                             @RequestParam(defaultValue = "") String role,
                             Model model, RedirectAttributes redirect) {
        String error = userService.createAccountAsAdmin(username, password, confirmPassword, role);
        if (error != null) {
            model.addAttribute("error", error);
            model.addAttribute("formUsername", username);
            model.addAttribute("formRole", role);
            return "admin-accounts";
        }
        redirect.addFlashAttribute("notice", "Account created.");
        return "redirect:/admin/accounts";
    }

    /* ------------------------------------------ Accounts > Reset password */

    @GetMapping("/accounts/reset-password")
    public String resetPasswordPage(Authentication authentication, Model model) {
        model.addAttribute("users", userService.otherUsers(currentUserId(authentication)));
        return "admin-reset-password";
    }

    @PostMapping("/accounts/reset-password")
    public String resetPassword(Authentication authentication,
                                @RequestParam(defaultValue = "") String userId,
                                @RequestParam(defaultValue = "") String password,
                                @RequestParam(defaultValue = "") String confirmPassword,
                                Model model, RedirectAttributes redirect) {
        String adminId = currentUserId(authentication);
        String error = userService.resetPassword(adminId, userId, password, confirmPassword);
        if (error != null) {
            model.addAttribute("error", error);
            model.addAttribute("formUserId", userId);
            model.addAttribute("users", userService.otherUsers(adminId));
            return "admin-reset-password";
        }
        User target = userService.findById(userId);
        redirect.addFlashAttribute("notice", "Password reset for " + target.getUsername() + ".");
        return "redirect:/admin/accounts/reset-password";
    }

    /* -------------------------------------------- Accounts > Display users */

    @GetMapping("/accounts/users")
    public String users(Authentication authentication, Model model) {
        model.addAttribute("users", userService.listUsers(currentUserId(authentication)));
        return "admin-users";
    }

    @PostMapping("/accounts/users/{id}/lock")
    public String lock(Authentication authentication, @PathVariable String id, RedirectAttributes redirect) {
        return setLocked(authentication, id, true, redirect);
    }

    @PostMapping("/accounts/users/{id}/unlock")
    public String unlock(Authentication authentication, @PathVariable String id, RedirectAttributes redirect) {
        return setLocked(authentication, id, false, redirect);
    }

    @PostMapping("/accounts/users/{id}/delete")
    public String delete(Authentication authentication, @PathVariable String id, RedirectAttributes redirect) {
        User target = userService.findById(id);
        String error = userService.deleteUser(currentUserId(authentication), id);
        return backToUsers(redirect, error, "Deleted " + (target == null ? "account" : target.getUsername()) + ".");
    }

    @GetMapping("/accounts/users/{id}/edit")
public String editPage(Authentication authentication, @PathVariable String id,
                       Model model, RedirectAttributes redirect) {
    User target = userService.findById(id);
    if (target == null || target.getUserId().equals(currentUserId(authentication))) {
        return backToUsers(redirect, target == null ? "That account no longer exists."
                : "Use Profile management for your own account.", null);
    }
    showEditForm(model, target, userService.settingsFor(target), null);
    return "admin-user-edit";
}

    @PostMapping("/accounts/users/{id}/edit")
    public String edit(Authentication authentication, @PathVariable String id,
                    @ModelAttribute("form") UserSettingsForm form,
                    Model model, RedirectAttributes redirect) {
        String error = userService.updateAccountSettings(currentUserId(authentication), id, form);
        if (error == null) {
            return backToUsers(redirect, null, "Account updated.");
        }
        User target = userService.findById(id);
        if (target == null) {
            return backToUsers(redirect, error, null);
        }
        showEditForm(model, target, form, error);
        return "admin-user-edit";
    }

    private static void showEditForm(Model model, User target, UserSettingsForm form, String error) {
        model.addAttribute("target", target);
        model.addAttribute("form", form);
        model.addAttribute("protocolOptions", UserSettingsForm.PROTOCOLS);
        if (error != null) model.addAttribute("error", error);
    }
   

    private String setLocked(Authentication authentication, String id, boolean locked, RedirectAttributes redirect) {
        User target = userService.findById(id);
        String error = userService.setLocked(currentUserId(authentication), id, locked);
        String name = target == null ? "account" : target.getUsername();
        return backToUsers(redirect, error, (locked ? "Locked " : "Unlocked ") + name + ".");
    }

    private static String backToUsers(RedirectAttributes redirect, String error, String notice) {
        redirect.addFlashAttribute(error != null ? "error" : "notice", error != null ? error : notice);
        return "redirect:/admin/accounts/users";
    }



    private String currentUserId(Authentication authentication) {
        return userService.findByUsername(authentication.getName()).getUserId();
    }
}

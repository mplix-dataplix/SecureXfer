package com.example.my_drive.controller;

import com.example.my_drive.model.Role;
import com.example.my_drive.model.User;
import com.example.my_drive.service.UserService;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

@Controller
@RequestMapping("/admin")
public class AdminController {

    private final UserService userService;

    public AdminController(UserService userService) {
        this.userService = userService;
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
    public String dashboard() {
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

    /** Placeholder: the page exists so the menu link works; the list comes later. */
    @GetMapping("/accounts/users")
    public String users() {
        return "admin-users";
    }

    private String currentUserId(Authentication authentication) {
        return userService.findByUsername(authentication.getName()).getUserId();
    }
}
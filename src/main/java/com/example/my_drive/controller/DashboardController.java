package com.example.my_drive.controller;

import com.example.my_drive.model.Role;
import com.example.my_drive.model.User;
import com.example.my_drive.service.DashboardService;
import com.example.my_drive.service.UserService;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;

/** The one dashboard entry point for every role. */
@Controller
public class DashboardController {

    private final long timeoutMinutes;
    private final UserService userService;
    private final DashboardService dashboardService;

    public DashboardController(@Value("${app.session.timeout-minutes}") long timeoutMinutes,
                               UserService userService, DashboardService dashboardService) {
        this.timeoutMinutes = timeoutMinutes;
        this.userService = userService;
        this.dashboardService = dashboardService;
    }

    /** Where everyone lands after signing in. Admin wins when someone holds both kinds of role. */
    @GetMapping("/dashboard")
    public String home(Authentication authentication) {
        boolean admin = authentication.getAuthorities().stream()
                .anyMatch(a -> Role.ADMIN_ACCESS.equals(a.getAuthority()));
        return admin ? "redirect:/admin/dashboard" : "redirect:/user/dashboard";
    }

    @GetMapping("/admin/dashboard")
    public String adminDashboard(Authentication authentication, Model model) {
        fill(authentication, model);
        return "admin-dashboard";
    }

    @GetMapping("/user/dashboard")
    public String userDashboard(Authentication authentication, Model model) {
        fill(authentication, model);
        return "dashboard";
    }

    private void fill(Authentication authentication, Model model) {
        User user = userService.findByUsername(authentication.getName());
        if (user == null) {
            throw new AccessDeniedException("Unknown account");
        }
        model.addAttribute("username", user.getUsername());
        model.addAttribute("timeoutMinutes", timeoutMinutes);
        model.addAttribute("stats", dashboardService.statsFor(user.getUserId()));
    }
}
package com.example.my_drive.controller;

import com.example.my_drive.model.Permission;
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

    /** Sign-in and old links land here and are sent on to the person's own area. */
    @GetMapping("/dashboard")
    public String entry() {
        return "redirect:" + Area.base() + "/dashboard";
    }

    /** The same page in every area; the person's access picks the view. */
    @GetMapping("/{area}/dashboard")
    public String dashboard(Authentication authentication, Model model) {
        User user = userService.findByUsername(authentication.getName());
        if (user == null) {
            throw new AccessDeniedException("Unknown account");
        }
        model.addAttribute("username", user.getUsername());
        model.addAttribute("timeoutMinutes", timeoutMinutes);
        model.addAttribute("stats", dashboardService.statsFor(user.getUserId()));
        return user.can(Permission.VIEW_ADMIN_DASHBOARD) ? "admin-dashboard" : "dashboard";
    }
}
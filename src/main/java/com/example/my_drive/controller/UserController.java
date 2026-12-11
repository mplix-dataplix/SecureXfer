package com.example.my_drive.controller;

import com.example.my_drive.model.User;
import com.example.my_drive.service.DashboardService;
import com.example.my_drive.service.UserService;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;

@Controller
@RequestMapping("/user")
public class UserController {
    private final long timeoutMinutes;
    private final UserService userService;
    private final DashboardService dashboardService;

    public UserController(@Value("${app.session.timeout-minutes}") long timeoutMinutes,
                          UserService userService, DashboardService dashboardService)
    {
        this.timeoutMinutes=timeoutMinutes;
        this.userService=userService;
        this.dashboardService=dashboardService;
    }

    @GetMapping("/dashboard")
    public String dashboard(Authentication authentication, Model model)
    {
        User user = userService.findByUsername(authentication.getName());
        if (user == null) {
            throw new AccessDeniedException("Unknown account");
        }
        model.addAttribute("username",authentication.getName());
        model.addAttribute("timeoutMinutes",timeoutMinutes);
        model.addAttribute("stats", dashboardService.statsFor(user.getUserId()));
        return "dashboard";
    }
}
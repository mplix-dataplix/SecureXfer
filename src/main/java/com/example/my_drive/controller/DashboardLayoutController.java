package com.example.my_drive.controller;

import com.example.my_drive.model.User;
import com.example.my_drive.service.DashboardLayoutService;
import com.example.my_drive.service.UserService;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;

import java.util.Map;

/** Editing the dashboard layout. Every address here needs EDIT_DASHBOARD (SecurityConfig). */
@Controller
@RequestMapping("/{area}/dashboard/layout")
public class DashboardLayoutController {

    private final DashboardLayoutService layouts;
    private final UserService users;

    public DashboardLayoutController(DashboardLayoutService layouts, UserService users) {
        this.layouts = layouts;
        this.users = users;
    }

    /** Editing happens on the dashboard itself. */
    @GetMapping
    public String edit() {
        return "redirect:" + Area.base() + "/dashboard?edit=true";
    }

    @PostMapping
    public String save(Authentication authentication, @RequestParam Map<String, String> form) {
        layouts.save(userId(authentication), "all".equals(form.get("scope")), form);
        return "redirect:" + Area.base() + "/dashboard";
    }

    @PostMapping("/reset")
    public String reset(Authentication authentication, @RequestParam("scope") String scope) {
        layouts.reset(userId(authentication), "all".equals(scope));
        return "redirect:" + Area.base() + "/dashboard";
    }

    private String userId(Authentication authentication) {
        User user = users.findByUsername(authentication.getName());
        if (user == null) throw new AccessDeniedException("Unknown account");
        return user.getUserId();
    }
}
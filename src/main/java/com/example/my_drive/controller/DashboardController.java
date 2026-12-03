package com.example.my_drive.controller;

import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;

@Controller
public class DashboardController {



    @GetMapping("/")
    public String home() 
    {
        return "redirect:/dashboard";
    }

    @GetMapping("/dashboard")
    public String showDashboard(Authentication authentication) {
        boolean admin=authentication.getAuthorities().stream()
        .anyMatch(a-> a.getAuthority().equals("ROLE_ADMIN"));
        return admin ? "redirect:/admin/dashboard":"redirect:/user/dashboard";

    }
}
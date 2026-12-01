package com.example.my_drive.controller;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;

@Controller
public class DashboardController {

    private final long timeoutMinutes;

    public DashboardController(@Value("${app.session.timeout-minutes}") long timeoutMinutes) 
    {
        this.timeoutMinutes=timeoutMinutes;
    }

    @GetMapping("/")
    public String home() 
    {
        return "redirect:/dashboard";
    }

    @GetMapping("/dashboard")
    public String showDashboard(Authentication authentication,Model model) {
        model.addAttribute("username",authentication.getName());
        model.addAttribute("timeoutMinutes",timeoutMinutes);
        return "dashboard";
    }
}
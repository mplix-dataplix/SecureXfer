package com.example.my_drive.controller;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;

@Controller 
@RequestMapping("/user")
public class UserController {
    private final long timeoutMinutes;

    public UserController(@Value("${app.session.timeout-minutes}") long timeoutMinutes)
    {
        this.timeoutMinutes=timeoutMinutes;
    }

    @GetMapping("/dashboard")
    public String dashboard(Authentication authentication, Model model)
    {
        model.addAttribute("username",authentication.getName());
        model.addAttribute("timeoutMinutes",timeoutMinutes);
        return "dashboard";
    }


    
}

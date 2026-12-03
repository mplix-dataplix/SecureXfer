package com.example.my_drive.controller;

import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.bind.annotation.ModelAttribute;

@ControllerAdvice
public class NavAdvice {

    @ModelAttribute
    public void navigation(Authentication authentication,Model model)
     {
        if (authentication==null || authentication instanceof AnonymousAuthenticationToken) 
            return;
        
        boolean admin=authentication.getAuthorities().stream()
                .anyMatch(a -> a.getAuthority().equals("ROLE_ADMIN"));
        model.addAttribute("username",authentication.getName());
        model.addAttribute("isAdmin",admin);
        model.addAttribute("navBase",admin ? "/admin" : "/user");
    }
}
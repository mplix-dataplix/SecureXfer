package com.example.my_drive.controller;

import com.example.my_drive.model.Role;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.bind.annotation.ModelAttribute;

import java.util.stream.Collectors;

@ControllerAdvice
public class NavAdvice {

    @ModelAttribute
    public void navigation(Authentication authentication,Model model)
     {
        if (authentication==null || authentication instanceof AnonymousAuthenticationToken) 
            return;
        
        boolean admin=authentication.getAuthorities().stream()
                .anyMatch(a -> Role.ADMIN_ACCESS.equals(a.getAuthority()));
        String roles=authentication.getAuthorities().stream()
                .map(GrantedAuthority::getAuthority)
                .filter(a -> a.startsWith("ROLE_"))
                .map(a -> a.substring("ROLE_".length()))
                .collect(Collectors.joining(", "));
        model.addAttribute("username",authentication.getName());
        model.addAttribute("currentRoles",roles);
        model.addAttribute("isAdmin",admin);
        model.addAttribute("navBase",""); // for pages not yet updated; delete once no template uses it
    }
}
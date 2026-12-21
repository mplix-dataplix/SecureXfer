package com.example.my_drive.controller;

import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.bind.annotation.ModelAttribute;

import java.util.Set;
import java.util.stream.Collectors;

@ControllerAdvice
public class NavAdvice {

    @ModelAttribute
    public void navigation(Authentication authentication,Model model)
     {
        if (authentication==null || authentication instanceof AnonymousAuthenticationToken) 
            return;
        
        
        Set<String> perms=authentication.getAuthorities().stream()
                .map(GrantedAuthority::getAuthority)
                .filter(a -> !a.startsWith("ROLE_"))
                .collect(Collectors.toSet());
        String roles=authentication.getAuthorities().stream()
                .map(GrantedAuthority::getAuthority)
                .filter(a -> a.startsWith("ROLE_"))
                .map(a -> a.substring("ROLE_".length()))
                .collect(Collectors.joining(", "));
        model.addAttribute("username",authentication.getName());
        model.addAttribute("currentRoles",roles);
        model.addAttribute("perms",perms);
        model.addAttribute("navBase",""); // for pages not yet updated; delete once no template uses it
    }
}
package com.example.my_drive.controller;

import com.example.my_drive.model.Role;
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
        
        // ROLE_<name> and AREA_<area> are not permissions; everything else is, and templates ask perms.contains('MANAGE_USERS')
        Set<String> perms=authentication.getAuthorities().stream()
                .map(GrantedAuthority::getAuthority)
                .filter(a -> !a.startsWith("ROLE_") && !a.startsWith(Role.AREA_AUTHORITY))
                .collect(Collectors.toSet());
        String roles=authentication.getAuthorities().stream()
                .map(GrantedAuthority::getAuthority)
                .filter(a -> a.startsWith("ROLE_"))
                .map(a -> a.substring("ROLE_".length()))
                .collect(Collectors.joining(", "));
        model.addAttribute("username",authentication.getName());
        model.addAttribute("currentRoles",roles);
        model.addAttribute("perms",perms);
        String area=Area.of(authentication);
        model.addAttribute("area",area);
        model.addAttribute("navBase","/"+area);   // templates build every link as ${navBase}/feature
    }
}
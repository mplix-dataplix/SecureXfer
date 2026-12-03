package com.example.my_drive.controller;

import com.example.my_drive.model.Role;
import com.example.my_drive.model.User;
import com.example.my_drive.service.UserService;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

@Controller 
@RequestMapping ("/admin")


public class AdminController {
    private final UserService userService;

    public AdminController(UserService userService)
    {
        this.userService=userService;
    }

    @ModelAttribute 
    public void requireAdmin(Authentication authentication)
    {
        User current =userService.findByUsername(authentication.getName());
        if(current==null || current.getRole()!=Role.ADMIN)
        {
            throw new AccessDeniedException("Admin role required");
        }
    }

    private void populate(Authentication authentication, Model model)
    {
        model.addAttribute("username",authentication.getName());
        model.addAttribute("users",userService.listUsers());
    }

    @GetMapping("/dashboard")
    public String dashboard(Authentication authentication,Model model)
     {
        populate(authentication,model);
        return "admin-dashboard";
    }
    
    @PostMapping("/users")
    public String createUser(Authentication authentication,@RequestParam(defaultValue = "") String username,@RequestParam(defaultValue = "") String email,@RequestParam(defaultValue = "") String password,@RequestParam(defaultValue = "") String confirmPassword,@RequestParam(defaultValue = "") String role,Model model, RedirectAttributes redirect) {
        
        String error=userService.createAccountAsAdmin(username,email,password,confirmPassword,role);
        if(error!=null) 
        {
            populate(authentication,model);
            model.addAttribute("error",error);
            model.addAttribute("formUsername",username);
            model.addAttribute("formEmail",email);
            model.addAttribute("formRole",role);
            return "admin-dashboard";
        }
        redirect.addFlashAttribute("notice","Account created.");
        return "redirect:/admin/dashboard";
    }

    @PostMapping("/users/{userId}/role")
    public String changeRole(Authentication authentication,@PathVariable String userId,@RequestParam(defaultValue = "") String role,RedirectAttributes redirect) {
        String error=userService.changeRole(authentication.getName(),userId,role);
        if(error!=null) 
        {
            redirect.addFlashAttribute("error",error);
        } 
        else 
        {
            redirect.addFlashAttribute("notice","Role updated.");
        }
        return "redirect:/admin/dashboard";
    }


    
}

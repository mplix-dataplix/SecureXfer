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



    @GetMapping("/dashboard")
    public String dashboard(Authentication authentication,Model model)
     {
        model.addAttribute("username",authentication.getName());
        return "admin-dashboard";
    }
    
    @PostMapping("/users")
    public String createUser(Authentication authentication,@RequestParam(defaultValue = "") String username,@RequestParam(defaultValue = "") String password,@RequestParam(defaultValue = "") String confirmPassword,@RequestParam(defaultValue = "") String role,Model model, RedirectAttributes redirect) {
        
        String error=userService.createAccountAsAdmin(username,password,confirmPassword,role);
        if(error!=null) 
        {
            model.addAttribute("username",authentication.getName());
            model.addAttribute("error",error);
            model.addAttribute("formUsername",username);

            model.addAttribute("formRole",role);
            return "admin-dashboard";
        }
        redirect.addFlashAttribute("notice","Account created.");
        return "redirect:/admin/dashboard";
    }




    
}

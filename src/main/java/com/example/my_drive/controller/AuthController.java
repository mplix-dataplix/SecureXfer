package com.example.my_drive.controller;

import com.example.my_drive.service.UserService;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;


@Controller
public class AuthController {

    private final UserService userService;

    public AuthController(UserService userService) {
        this.userService=userService;
    }

    @GetMapping("/login")
    public String showLoginPage(Authentication authentication) {
        return isSignedIn(authentication) ? "redirect:/dashboard" : "login";
    }

    @GetMapping("/register")
    public String showRegisterPage(Authentication authentication) {
        return isSignedIn(authentication) ? "redirect:/dashboard" : "register";
    }

    @PostMapping("/register")
    public String registerUser(@RequestParam(defaultValue = "") String username,@RequestParam(defaultValue = "") String email,@RequestParam(defaultValue = "") String password,@RequestParam(defaultValue = "") String confirmPassword,Model model) {
        String error=userService.register(username,email,password,confirmPassword);
        if(error!=null) 
            {
            model.addAttribute("error",error);
            model.addAttribute("username",username);
            model.addAttribute("email",email);
            return "register";
        }
        return "redirect:/login?registered";
    }

    private boolean isSignedIn(Authentication authentication) {
        return authentication!= null && authentication.isAuthenticated()&& !(authentication instanceof AnonymousAuthenticationToken);
    }
}
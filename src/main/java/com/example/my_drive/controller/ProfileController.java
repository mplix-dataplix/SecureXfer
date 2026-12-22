package com.example.my_drive.controller;


import com.example.my_drive.model.User;
import com.example.my_drive.service.UserService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.security.core.Authentication;
import org.springframework.security.web.authentication.logout.SecurityContextLogoutHandler;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;

@Controller
public class ProfileController {

    private final UserService userService;
    public ProfileController(UserService userService) 
    {
        this.userService=userService;
    }

       @GetMapping("/{area}/profile")
    public String showProfile(Authentication authentication, Model model) {
        addProfile(authentication, model);
        return "profile";
    }

    @PostMapping("/{area}/profile/password")
    public String changePassword(Authentication authentication, HttpServletRequest request, HttpServletResponse response,
                                 @RequestParam(defaultValue = "") String currentPassword,
                                 @RequestParam(defaultValue = "") String newPassword,
                                 @RequestParam(defaultValue = "") String confirmNewPassword,
                                 Model model) {
        String error = userService.changePassword(authentication.getName(), currentPassword, newPassword, confirmNewPassword);
        if (error != null) {
            addProfile(authentication, model);
            model.addAttribute("error", error);      // shown as a toast by the layout
            return "profile";
        }

        new SecurityContextLogoutHandler().logout(request, response, authentication);
        return "redirect:/login?passwordChanged";
    }

    private void addProfile(Authentication authentication, Model model) {
        User user = userService.findByUsername(authentication.getName());
        model.addAttribute("username", authentication.getName());
        model.addAttribute("enabled", user != null && user.isEnabled());
    }
}
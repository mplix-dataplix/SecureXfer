package com.example.my_drive.controller;

import com.example.my_drive.model.User;
import com.example.my_drive.service.ShareService;
import com.example.my_drive.service.UserService;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;

@Controller
@RequestMapping({"/user/shared", "/admin/shared"})
public class SharedController {

    private final ShareService shareService;
    private final UserService userService;

    public SharedController(ShareService shareService, UserService userService) {
        this.shareService = shareService;
        this.userService = userService;
    }

    @GetMapping
    public String shared(Authentication authentication, Model model) {
        User user = userService.findByUsername(authentication.getName());
        if (user == null) {
            throw new AccessDeniedException("Unknown account");
        }
        model.addAttribute("sent", shareService.getSent(user.getUserId()));
        model.addAttribute("received", shareService.getReceived(user.getUserId()));
        return "shared";
    }
}
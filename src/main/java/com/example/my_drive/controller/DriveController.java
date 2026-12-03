package com.example.my_drive.controller;

import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;

@Controller
public class DriveController {

    @GetMapping({"/user/drive", "/admin/drive"})
    public String drive() {
        return "drive";
    }
}
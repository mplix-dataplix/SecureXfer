package com.example.my_drive.controller;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.multipart.MultipartException;

@ControllerAdvice
public class UploadErrorAdvice {

    @ExceptionHandler(MultipartException.class)
    public String uploadRejected(HttpServletRequest request) {
        String base = request.getServletPath().startsWith("/admin") ? "/admin" : "/user";
        return "redirect:" + base + "/drive?uploadError";
    }
}
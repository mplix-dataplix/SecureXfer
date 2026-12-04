package com.example.my_drive.controller;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.multipart.MultipartException;

import java.io.IOException;

@ControllerAdvice
public class UploadErrorAdvice {

    @ExceptionHandler(MultipartException.class)
    public void uploadRejected(HttpServletRequest request, HttpServletResponse response) throws IOException {
        if ("XMLHttpRequest".equals(request.getHeader("X-Requested-With"))) {
            response.setStatus(HttpServletResponse.SC_REQUEST_ENTITY_TOO_LARGE);
            response.setContentType("application/json");
            response.getWriter().write("{\"error\":\"The file is too large.\"}");
            return;
        }
        String base = request.getServletPath().startsWith("/admin") ? "/admin" : "/user";
        response.sendRedirect(request.getContextPath() + base + "/drive?uploadError");
    }
}
package com.example.my_drive.controller;

import com.example.my_drive.config.IdleTimeoutFilter;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

@RestController
@RequestMapping("/api/session")
public class SessionController {

    private final long timeoutMinutes;

    public SessionController(@Value("${app.session.timeout-minutes}") long timeoutMinutes) {
        this.timeoutMinutes=timeoutMinutes;
    }

    @GetMapping("/status")
    public Map<String,Object> status(HttpServletRequest request) 
    {
        return remaining(request);
    }

    @PostMapping("/keepalive")
    public Map<String, Object> keepAlive(HttpServletRequest request) 
    {
        return remaining(request);
    }

    private Map<String, Object> remaining(HttpServletRequest request) 
    {
        long seconds=IdleTimeoutFilter.remainingSeconds(request.getSession(false),timeoutMinutes);
        return Map.of("authenticated",seconds>0, "remainingSeconds",seconds);
    }
}
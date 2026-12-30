package com.example.my_drive.config;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.event.EventListener;
import org.springframework.security.authentication.event.AbstractAuthenticationFailureEvent;
import org.springframework.security.authentication.event.AuthenticationSuccessEvent;
import org.springframework.security.authentication.event.LogoutSuccessEvent;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.security.Principal;

/** Records sign-ins, sign-outs and every change a signed-in person asks for (all POST requests). */
@Component
public class AuditLog extends OncePerRequestFilter {

    private static final Logger log = LoggerFactory.getLogger("audit");

    @EventListener
    void signedIn(AuthenticationSuccessEvent e) {
        log.info("Sign-in: user={}", e.getAuthentication().getName());
    }

    @EventListener
    void signInFailed(AbstractAuthenticationFailureEvent e) {
        log.warn("Sign-in failed: user={} reason={}", e.getAuthentication().getName(),
                e.getException().getClass().getSimpleName());
    }

    @EventListener
    void signedOut(LogoutSuccessEvent e) {
        log.info("Sign-out: user={}", e.getAuthentication().getName());
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        Principal user = request.getUserPrincipal();
        String address = request.getRequestURI();
        chain.doFilter(request, response);
        if (user != null && request.getMethod().equals("POST")) {
            log.info("Action: user={} ip={} request={} status={}", user.getName(), request.getRemoteAddr(),
                    address, response.getStatus());
        }
    }
}
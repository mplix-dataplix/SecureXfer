package com.example.my_drive.controller;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;

import java.io.IOException;

/**
 * Keeps people in their own area. A signed-in person whose area is "superadmin" who opens /user/drive
 * is sent on to /superadmin/drive (links, bookmarks and old tabs keep working). The area is only
 * the address: what the person may DO is still decided by their permissions in SecurityConfig.
 */
@Component
public class AreaInterceptor implements HandlerInterceptor {

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler)
            throws IOException {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication == null || authentication instanceof AnonymousAuthenticationToken) {
            return true;                                   // not signed in: SecurityConfig deals with that
        }
        String path = request.getRequestURI().substring(request.getContextPath().length());   // e.g. /user/drive
        if (path.length() < 2) {
            return true;
        }
        int slash = path.indexOf('/', 1);
        String first = slash < 0 ? path.substring(1) : path.substring(1, slash);
        String own = Area.of(authentication);
        if (first.equals(own)) {
            return true;
        }

        String method = request.getMethod();
        if ("GET".equals(method) || "HEAD".equals(method)) {
            String rest = slash < 0 ? "" : path.substring(slash);          // always starts with "/", so it stays on this site
            String query = request.getQueryString();
            response.sendRedirect(request.getContextPath() + "/" + own + rest + (query == null ? "" : "?" + query));
        } else {
            response.sendError(HttpServletResponse.SC_FORBIDDEN);          // never replay a form post somewhere else
        }
        return false;
    }
}

package com.example.my_drive.controller;

import com.example.my_drive.model.Permission;
import com.example.my_drive.model.User;
import com.example.my_drive.service.DashboardLayoutService;
import com.example.my_drive.service.DashboardService;
import com.example.my_drive.service.DashboardWidgetService;
import com.example.my_drive.service.UserService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

/** The one dashboard entry point for every role. */
@Controller
public class DashboardController {

    private static final Logger log = LoggerFactory.getLogger(DashboardController.class);

    private final DashboardWidgetService widgetService;
    private final DashboardLayoutService layoutService;
    private final long timeoutMinutes;
    private final UserService userService;
    private final DashboardService dashboardService;

    public DashboardController(@Value("${app.session.timeout-minutes}") long timeoutMinutes,
                               UserService userService, DashboardService dashboardService,
                               DashboardWidgetService widgetService,
                               DashboardLayoutService layoutService) {
        this.layoutService = layoutService;
        this.widgetService = widgetService;
        this.timeoutMinutes = timeoutMinutes;
        this.userService = userService;
        this.dashboardService = dashboardService;
    }

    /** Sign-in and old links land here and are sent on to the person's own area. */
    @GetMapping("/dashboard")
    public String entry() {
        return "redirect:" + Area.base() + "/dashboard";
    }

    /** The same page in every area; the person's access picks the view. */
    @GetMapping("/{area}/dashboard")
    public String dashboard(Authentication authentication, Model model,
                            @RequestParam(value = "edit", defaultValue = "false") boolean edit) {
        User user = userService.findByUsername(authentication.getName());
        if (user == null) {
            throw new AccessDeniedException("Unknown account");
        }
        model.addAttribute("username", user.getUsername());
        model.addAttribute("timeoutMinutes", timeoutMinutes);
        model.addAttribute("stats", dashboardService.statsFor(user.getUserId()));
        model.addAttribute("today", LocalDate.now().format(DateTimeFormatter.ofPattern("EEEE, d MMMM", Locale.ENGLISH)));
        if (user.can(Permission.VIEW_ADMIN_DASHBOARD) && user.can(Permission.VIEW_DASHBOARD_WIDGETS)) {
            try {
                model.addAttribute("kpis", widgetService.summary());
                model.addAttribute("heat", widgetService.heatmap());
            } catch (RuntimeException e) {
                log.error("Dashboard summary failed", e);       // the page still opens
                model.addAttribute("kpiError", true);
            }
        }
        model.addAttribute("editing", edit && user.can(Permission.EDIT_DASHBOARD)
                && user.can(Permission.VIEW_DASHBOARD_WIDGETS));
        model.addAttribute("layout",
                layoutService.cardsFor(user.getUserId(), user.can(Permission.EDIT_DASHBOARD)));
        return user.can(Permission.VIEW_ADMIN_DASHBOARD) ? "admin-dashboard" : "dashboard";
    }
}
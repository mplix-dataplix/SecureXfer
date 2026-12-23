package com.example.my_drive.controller;

import com.example.my_drive.model.WidgetResult;
import com.example.my_drive.service.DashboardWidgetService;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.RequestMapping;

import java.util.function.Supplier;

/**
 * One address per dashboard card; each returns just that card's HTML. Needs VIEW_DASHBOARD_WIDGETS (SecurityConfig).
 * A card that fails comes back as its own "error" state, so the others and the page are never affected.
 */
@Controller
@RequestMapping("/{area}/dashboard/widgets")
public class DashboardWidgetController {

    private static final Logger log = LoggerFactory.getLogger(DashboardWidgetController.class);

    private final DashboardWidgetService widgets;

    public DashboardWidgetController(DashboardWidgetService widgets) {
        this.widgets = widgets;
    }

    /** Live numbers must never come from the browser's cache. */
    @ModelAttribute
    void noStore(HttpServletResponse response) {
        response.setHeader("Cache-Control", "no-store");
    }

    @GetMapping("/product")
    public String product(Model model) {
        return card(model, "product", widgets::products);
    }

    @GetMapping("/customer")
    public String customer(Model model) {
        return card(model, "customer", widgets::products);
    }

    @GetMapping("/versions")
    public String versions(Model model) {
        return card(model, "versions", widgets::softwareVersions);
    }

    @GetMapping("/transfers")
    public String transfers(Model model) {
        return card(model, "transfers", widgets::transfers);
    }

    @GetMapping("/locked")
    public String locked(Model model) {
        return card(model, "locked", widgets::lockedAccounts);
    }

    @GetMapping("/volume")
    public String volume(Model model) {
        return card(model, "volume", widgets::volumeTrend);
    }

    @GetMapping("/uploaders")
    public String uploaders(Model model) {
        return card(model, "uploaders", widgets::topUploaders);
    }

    @GetMapping("/health")
    public String health(Model model) {
        return card(model, "health", widgets::health);
    }

    @GetMapping("/users")
    public String users(Model model) {
        return card(model, "users", widgets::activeUsers);
    }

    @GetMapping("/trend")
    public String trend(Model model) {
        return card(model, "trend", widgets::uploadTrend);
    }

    @GetMapping("/recent")
    public String recent(Model model) {
        return card(model, "recent", widgets::recentUploads);
    }

    private <T> String card(Model model, String name, Supplier<WidgetResult<T>> load) {
        WidgetResult<T> result;
        try {
            result = load.get();
        } catch (RuntimeException e) {
            log.error("Dashboard card '{}' failed", name, e);
            result = WidgetResult.error();
        }
        model.addAttribute("w", result);
        return "fragments/widgets :: " + name;
    }
}
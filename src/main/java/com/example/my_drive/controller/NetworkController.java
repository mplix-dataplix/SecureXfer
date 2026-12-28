package com.example.my_drive.controller;

import com.example.my_drive.service.NetworkService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.util.function.Supplier;

/** SecurityConfig requires MANAGE_NETWORK for /{area}/network/**. */
@Controller
@RequestMapping("/{area}/network")
public class NetworkController {

    private final NetworkService network;

    public NetworkController(NetworkService network) {
        this.network = network;
    }

    @GetMapping
    public String page(Model model, HttpServletRequest request) {
        model.addAttribute("scheme", request.getScheme());
        model.addAttribute("port", request.getServerPort());
        try {
            var now = network.current();
            model.addAttribute("now", now);
            model.addAttribute("routes", network.routes());
            model.addAttribute("saved", network.savedRoutes(now.connection()));
        } catch (RuntimeException e) {
            model.addAttribute("error", e.getMessage());
        }
        model.addAttribute("pending", network.pending());
        model.addAttribute("seconds", NetworkService.ROLLBACK_SECONDS);
        return "admin-network";
    }

    @PostMapping("/settings")
    public String settings(@RequestParam String address, @RequestParam String mask, @RequestParam String gateway,
                           @RequestParam(defaultValue = "") String dns, HttpSession session, RedirectAttributes r) {
        return review(() -> network.settingsChange(address, mask, gateway, dns), session, r);
    }

    @PostMapping("/routes")
    public String add(@RequestParam String address, @RequestParam String mask, @RequestParam String gateway,
                      HttpSession session, RedirectAttributes r) {
        return review(() -> network.addRoute(address, mask, gateway), session, r);
    }

    @PostMapping("/routes/remove")
    public String remove(@RequestParam String route, HttpSession session, RedirectAttributes r) {
        return review(() -> network.removeRoute(route), session, r);
    }

    /** Nothing changes yet: the person sees the warning first. */
    private String review(Supplier<NetworkService.Change> change, HttpSession session, RedirectAttributes r) {
        try {
            var c = change.get();
            session.setAttribute("networkChange", c);
            r.addFlashAttribute("change", c);
        } catch (RuntimeException e) {
            r.addFlashAttribute("error", e.getMessage());
        }
        return back();
    }

    @PostMapping("/apply")
    public String apply(HttpSession session, RedirectAttributes r) {
        var change = (NetworkService.Change) session.getAttribute("networkChange");
        session.removeAttribute("networkChange");
        return act(() -> {
            if (change == null) throw new IllegalStateException("Nothing to apply. Enter the change again.");
            network.apply(change);
        }, "Applying. Keep the change before the time runs out.", r);
    }

    @PostMapping("/keep")
    public String keep(RedirectAttributes r) {
        return act(network::keep, "The new settings are kept.", r);
    }

    @PostMapping("/revert")
    public String revert(RedirectAttributes r) {
        return act(network::revert, "Restoring the old settings.", r);
    }

    private String act(Runnable action, String done, RedirectAttributes r) {
        try {
            action.run();
            r.addFlashAttribute("notice", done);
        } catch (RuntimeException e) {
            r.addFlashAttribute("error", e.getMessage());
        }
        return back();
    }

    private static String back() {
        return "redirect:" + Area.base() + "/network";
    }
}
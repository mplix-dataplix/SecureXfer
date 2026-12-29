package com.example.my_drive.controller;

import com.example.my_drive.service.NtpService;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

/** SecurityConfig requires MANAGE_TIME for /{area}/ntp/**. */
@Controller
@RequestMapping("/{area}/ntp")
public class NtpController {

    private final NtpService ntp;

    public NtpController(NtpService ntp) {
        this.ntp = ntp;
    }

    @GetMapping
    public String page(Model model) {
        try {
            model.addAttribute("now", ntp.status());
            model.addAttribute("zones", ntp.zones());
        } catch (RuntimeException e) {
            model.addAttribute("error", e.getMessage());
        }
        return "admin-ntp";
    }

    @PostMapping
    public String save(@RequestParam String primary, @RequestParam String secondary, @RequestParam String zone,
                       @RequestParam(defaultValue = "") String time, RedirectAttributes r) {
        return act(() -> ntp.save(primary, secondary, zone, time),
                time.isBlank() ? "Saved." : "Saved. The time was set manually and automatic sync is now off.", r);
    }

    @PostMapping("/start")
    public String start(RedirectAttributes r) {
        return act(ntp::start, "Time service started. Automatic sync is on.", r);
    }

    @PostMapping("/stop")
    public String stop(RedirectAttributes r) {
        return act(ntp::stop, "Time service stopped. Automatic sync is off.", r);
    }

    private String act(Runnable action, String done, RedirectAttributes r) {
        try {
            action.run();
            r.addFlashAttribute("notice", done);
        } catch (RuntimeException e) {
            r.addFlashAttribute("failed", e.getMessage());
        }
        return "redirect:" + Area.base() + "/ntp";
    }
}
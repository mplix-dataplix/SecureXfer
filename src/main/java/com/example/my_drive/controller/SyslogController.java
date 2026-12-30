package com.example.my_drive.controller;

import com.example.my_drive.service.SyslogService;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

/** SecurityConfig requires MANAGE_SYSLOG for /{area}/syslog/**. */
@Controller
@RequestMapping("/{area}/syslog")
public class SyslogController {

    private final SyslogService syslog;

    public SyslogController(SyslogService syslog) {
        this.syslog = syslog;
    }

    @GetMapping
    public String page(Model model) {
        if (!model.containsAttribute("c")) model.addAttribute("c", syslog.config());
        model.addAttribute("protocols", SyslogService.PROTOCOLS);
        model.addAttribute("severities", SyslogService.SEVERITIES);
        return "admin-syslog";
    }

    @PostMapping
    public String submit(@RequestParam(defaultValue = "false") boolean enabled, @RequestParam String host,
                         @RequestParam int port, @RequestParam String protocol, @RequestParam int facility,
                         @RequestParam String severity, @RequestParam String appName,
                         @RequestParam String action, RedirectAttributes r) {
        var c = new SyslogService.Config(enabled, host.trim(), port, protocol, facility, severity, appName.trim());
        boolean test = action.equals("test");
        try {
            if (test) syslog.test(c);
            else syslog.save(c);
            r.addFlashAttribute("notice", !test ? "Saved."
                    : protocol.equals("UDP") ? "Test message sent. UDP cannot confirm it arrived: check the server."
                    : "Connected and sent the test message.");
        } catch (Exception e) {
            r.addFlashAttribute("failed", (test ? "Test failed: " : "Not saved: ") + e.getMessage());
        }
        r.addFlashAttribute("c", c);       // keep what was typed
        return "redirect:" + Area.base() + "/syslog";
    }
}
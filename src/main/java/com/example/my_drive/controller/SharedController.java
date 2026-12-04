package com.example.my_drive.controller;

import com.example.my_drive.model.User;
import com.example.my_drive.service.FileService;
import com.example.my_drive.service.ShareService;
import com.example.my_drive.service.UserService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.core.io.Resource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.io.IOException;

@Controller
@RequestMapping({"/user/shared", "/admin/shared"})
public class SharedController {

    private final ShareService shareService;
    private final FileService fileService;
    private final UserService userService;

    public SharedController(ShareService shareService, FileService fileService, UserService userService) {
        this.shareService = shareService;
        this.fileService = fileService;
        this.userService = userService;
    }

    @GetMapping
    public String shared(Authentication authentication, Model model) {
        String userId = userId(authentication);
        model.addAttribute("sent", shareService.getSent(userId));
        model.addAttribute("received", shareService.getReceived(userId));
        return "shared";
    }

    @GetMapping("/download/{shareId}")
    public ResponseEntity<Resource> download(Authentication authentication, @PathVariable long shareId) {
        try {
            FileService.Download file = shareService.downloadShared(shareId, userId(authentication));
            return ResponseEntity.ok()
                    .contentType(DriveController.mediaTypeOf(file.contentType()))
                    .header(HttpHeaders.CONTENT_DISPOSITION, DriveController.attachment(file.fileName()))
                    .body(file.resource());
        } catch (IOException e) {
            return ResponseEntity.notFound().build();
        }
    }

    @GetMapping("/download-folder/{shareId}")
    public void downloadFolder(Authentication authentication, @PathVariable long shareId,
                               HttpServletResponse response) throws IOException {
        ShareService.SharedZip shared;
        try {
            shared = shareService.prepareSharedZip(shareId, userId(authentication));
        } catch (IOException e) {
            response.sendError(HttpServletResponse.SC_NOT_FOUND);
            return;
        }
        response.setContentType("application/zip");
        response.setHeader(HttpHeaders.CONTENT_DISPOSITION,
                DriveController.attachment(shared.zip().zipName() + ".zip"));
        fileService.writeZip(shared.zip(), shared.ownerId(), response.getOutputStream());
    }

    @PostMapping("/unshare/{shareId}")
    public String unshare(Authentication authentication, HttpServletRequest request,
                          @PathVariable long shareId, RedirectAttributes redirect) {
        if (shareService.unshare(shareId, userId(authentication))) {
            redirect.addFlashAttribute("notice", "Sharing stopped.");
        } else {
            redirect.addFlashAttribute("error", "Share not found.");
        }
        return "redirect:" + (request.getServletPath().startsWith("/admin") ? "/admin" : "/user") + "/shared";
    }

    private String userId(Authentication authentication) {
        User user = userService.findByUsername(authentication.getName());
        if (user == null) {
            throw new AccessDeniedException("Unknown account");
        }
        return user.getUserId();
    }
}
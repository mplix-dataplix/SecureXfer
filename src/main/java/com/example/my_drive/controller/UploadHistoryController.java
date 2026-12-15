package com.example.my_drive.controller;

import com.example.my_drive.model.FileHistoryItem;
import com.example.my_drive.model.HistoryPage;
import com.example.my_drive.model.User;
import com.example.my_drive.service.CsvExport;
import com.example.my_drive.service.FileHistoryService;
import com.example.my_drive.service.UserService;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;

import java.time.LocalDate;
import java.util.List;

/**
 * Upload history: the files a person uploaded, both UPLOADED and DELETED.
 * /user/uploads  = your own files.   /admin/uploads = every user's files (admins only).
 */
@Controller
@RequestMapping({"/user/uploads", "/admin/uploads"})
public class UploadHistoryController {

    private final FileHistoryService historyService;
    private final UserService userService;

    public UploadHistoryController(FileHistoryService historyService, UserService userService) {
        this.historyService = historyService;
        this.userService = userService;
    }

    @GetMapping
    public String uploads(Authentication authentication, HttpServletRequest request, Model model,
                          @RequestParam(required = false)
                          @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                          @RequestParam(required = false)
                          @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
                          @RequestParam(required = false) String person,
                          @RequestParam(required = false) String within,
                          @RequestParam(required = false) String status,
                          @RequestParam(required = false) String sort,
                          @RequestParam(required = false) String dir,
                          @RequestParam(defaultValue = "1") int page,
                          @RequestParam(defaultValue = "5") int size) {

        String scope = scope(authentication, request);   // null = all users

        HistoryPage<FileHistoryItem> result = historyService.getPage(
                scope, from, to, person, within, status, sort, dir, page, size);

        model.addAttribute("rows", result.getItems());
        model.addAttribute("pg", result);
        model.addAttribute("allUsers", scope == null);
        model.addAttribute("from", from);
        model.addAttribute("to", to);
        model.addAttribute("person", person);
        model.addAttribute("within", within);
        model.addAttribute("statusFilter", FileHistoryService.statusKey(status));
        model.addAttribute("sort", FileHistoryService.sortKey(sort));
        model.addAttribute("dir", FileHistoryService.sortDir(dir));
        model.addAttribute("pageSizes", HistoryPage.SIZES);
        return "uploads";
    }

    @GetMapping("/export")
    public ResponseEntity<byte[]> export(Authentication authentication, HttpServletRequest request,
                                         @RequestParam(required = false)
                                         @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                                         @RequestParam(required = false)
                                         @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
                                         @RequestParam(required = false) String person,
                                         @RequestParam(required = false) String within,
                                         @RequestParam(required = false) String status,
                                         @RequestParam(required = false) List<String> ids,
                                         @RequestParam(required = false) String sort,
                                         @RequestParam(required = false) String dir) {
        String scope = scope(authentication, request);
        return CsvExport.downloadFiles("upload-history",
                historyService.getForExport(scope, from, to, person, within, status, ids, sort, dir),
                scope == null);
    }

    /** The username whose files to show, or null for everyone's (only on /admin/uploads, only for admins). */
    private String scope(Authentication authentication, HttpServletRequest request) {
        User user = userService.findByUsername(authentication.getName());
        if (user == null) throw new AccessDeniedException("Unknown account");
        if (request.getServletPath().startsWith("/admin")) {
            boolean admin = authentication.getAuthorities().stream()
                    .anyMatch(a -> a.getAuthority().equals("ROLE_ADMIN"));
            if (!admin) throw new AccessDeniedException("Admin role required");
            return null;
        }
        return user.getUsername();
    }
}
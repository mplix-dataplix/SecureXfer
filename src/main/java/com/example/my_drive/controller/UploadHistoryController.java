package com.example.my_drive.controller;

import com.example.my_drive.model.HistoryPage;
import com.example.my_drive.model.User;
import com.example.my_drive.service.CsvExport;
import com.example.my_drive.service.ShareService;
import com.example.my_drive.service.UserService;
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

@Controller
@RequestMapping({"/user/uploads", "/admin/uploads"})
public class UploadHistoryController {

    private final ShareService shareService;
    private final UserService userService;

    public UploadHistoryController(ShareService shareService, UserService userService) {
        this.shareService = shareService;
        this.userService = userService;
    }

    @GetMapping
    public String uploads(Authentication authentication, Model model,
                          @RequestParam(required = false)
                          @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                          @RequestParam(required = false)
                          @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
                          @RequestParam(required = false) String person,
                          @RequestParam(required = false) String within,
                          @RequestParam(required = false) String sort,
                         @RequestParam(required = false) String dir,
                         @RequestParam(defaultValue = "1") int page,
                          @RequestParam(defaultValue = "5") int size) {

        User user = userService.findByUsername(authentication.getName());

        if (user == null) {
            throw new AccessDeniedException("Unknown account");
        }

        HistoryPage<?> result = shareService.getSentPage(
                user.getUserId(), from, to, person, within, sort, dir, page, size
        );

        model.addAttribute("sent", result.getItems());
        model.addAttribute("pg", result);
        model.addAttribute("from", from);
        model.addAttribute("to", to);
        model.addAttribute("person", person);
        model.addAttribute("within", within);
        model.addAttribute("sort", ShareService.sortKey(sort));
        model.addAttribute("dir", ShareService.sortDir(dir));
        model.addAttribute("pageSizes", HistoryPage.SIZES);

        return "uploads";
    }

    @GetMapping("/export")
    public ResponseEntity<byte[]> export(Authentication authentication,@RequestParam(required = false)
                          @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                          @RequestParam(required = false)
                          @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
                          @RequestParam(required = false) String person,
                          @RequestParam(required = false) String within,
                          @RequestParam(required = false) List<String> ids,
                         @RequestParam(required = false) String sort,
                         @RequestParam(required = false) String dir) {
        User user = userService.findByUsername(authentication.getName());
        if (user == null) throw new AccessDeniedException("Unknown account");
        return CsvExport.download("upload-history",
                shareService.getSentForExport(user.getUserId(), from, to, person, within, ids, sort, dir),
                CsvExport.Mode.SENT);
    }
}
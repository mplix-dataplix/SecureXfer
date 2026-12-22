package com.example.my_drive.controller;

import com.example.my_drive.model.HistoryPage;
import com.example.my_drive.model.ShareItem;
import com.example.my_drive.service.CsvExport;
import com.example.my_drive.service.ShareService;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;

import java.time.LocalDate;
import java.util.List;

/** Needs VIEW_SHARE_REPORTS (SecurityConfig): every share on the system, with no way to open the files. */
@Controller
@RequestMapping("/{area}/share-reports")
public class ShareReportController {

    private final ShareService shareService;

    public ShareReportController(ShareService shareService) {
        this.shareService = shareService;
    }

    @GetMapping
    public String report(Model model,
                         @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                         @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
                         @RequestParam(required = false) String person,
                         @RequestParam(required = false) String within,
                         @RequestParam(required = false) String sort,
                         @RequestParam(required = false) String dir,
                         @RequestParam(defaultValue = "1") int page,
                         @RequestParam(defaultValue = "5") int size) {

        if (from != null && to != null && from.isAfter(to)) {
            LocalDate t = from; from = to; to = t;
        }
        
        HistoryPage<ShareItem> result = shareService.getReportPage(from, to, person, within, sort, dir, page, size);
        model.addAttribute("shares", result.getItems());
        model.addAttribute("pg", result);
        model.addAttribute("from", from);
        model.addAttribute("to", to);
        model.addAttribute("person", person);
        model.addAttribute("within", within);
        model.addAttribute("sort", ShareService.sortKey(sort));
        model.addAttribute("dir", ShareService.sortDir(dir));
        model.addAttribute("pageSizes", HistoryPage.SIZES);
        return "share-reports";
    }

    @GetMapping("/export")
    public ResponseEntity<byte[]> export(
                         @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                         @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
                         @RequestParam(required = false) String person,
                         @RequestParam(required = false) String within,
                         @RequestParam(required = false) List<String> ids,
                         @RequestParam(required = false) String sort,
                         @RequestParam(required = false) String dir) {
         if (from != null && to != null && from.isAfter(to)) {
            LocalDate t = from; from = to; to = t;
        }
        return CsvExport.download("share-reports",
                shareService.getReportForExport(from, to, person, within, ids, sort, dir));
    }
}
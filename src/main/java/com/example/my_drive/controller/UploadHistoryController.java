package com.example.my_drive.controller;

import com.example.my_drive.model.FileHistoryItem;
import com.example.my_drive.model.HistoryPage;
import com.example.my_drive.service.CsvExport;
import com.example.my_drive.service.FileHistoryService;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;

import java.time.LocalDate;
import java.util.List;

/**
 * Upload history of every user's files, both UPLOADED and DELETED.
 * Admin only (SecurityConfig restricts /admin/**).
 */
@Controller
@RequestMapping("/admin/uploads")
public class UploadHistoryController {

    private final FileHistoryService historyService;

    public UploadHistoryController(FileHistoryService historyService) {
        this.historyService = historyService;
    }

    @GetMapping
    public String uploads(Model model,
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

        if (from != null && to != null && from.isAfter(to)) {
            LocalDate t = from; from = to; to = t;
        }
        // scope = null means "all users"
        HistoryPage<FileHistoryItem> result = historyService.getPage(
                null, from, to, person, within, status, sort, dir, page, size);

        model.addAttribute("rows", result.getItems());
        model.addAttribute("pg", result);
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
    public ResponseEntity<byte[]> export(@RequestParam(required = false)
                                         @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                                         @RequestParam(required = false)
                                         @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
                                         @RequestParam(required = false) String person,
                                         @RequestParam(required = false) String within,
                                         @RequestParam(required = false) String status,
                                         @RequestParam(required = false) List<String> ids,
                                         @RequestParam(required = false) String sort,
                                         @RequestParam(required = false) String dir) {
        return CsvExport.downloadFiles("upload-history",
                historyService.getForExport(null, from, to, person, within, status, ids, sort, dir));
    }
}
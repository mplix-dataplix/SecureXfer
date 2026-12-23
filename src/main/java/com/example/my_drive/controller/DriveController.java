package com.example.my_drive.controller;

import com.example.my_drive.model.DriveFilter;
import com.example.my_drive.model.DriveItem;
import com.example.my_drive.model.DriveSort;
import com.example.my_drive.model.DriveView;
import com.example.my_drive.model.HistoryPage;
import com.example.my_drive.model.User;
import com.example.my_drive.service.FileService;
import com.example.my_drive.service.ShareService;
import com.example.my_drive.service.UserService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.io.Resource;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.InvalidMediaTypeException;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseBody;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;

@Controller
@RequestMapping("/{area}/drive")
public class DriveController {

    private static final Logger log = LoggerFactory.getLogger(DriveController.class);
    private final FileService fileService;
    private final UserService userService;
    private final ShareService shareService;

    public DriveController(FileService fileService, UserService userService, ShareService shareService) {
        this.fileService = fileService;
        this.userService = userService;
        this.shareService = shareService;
    }

    /* ------------------------------------------------------------------ browse */

    @GetMapping
    public String drive(Authentication authentication,
                        @RequestParam(defaultValue = "") String path,
                        @RequestParam(defaultValue = "") String q,
                        @RequestParam(defaultValue = "") String type,
                        @RequestParam(defaultValue = "") String within,
                        @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                        @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
                        @RequestParam(defaultValue = "1") int page,
                        @RequestParam(defaultValue = "0") int size,
                        @RequestParam(defaultValue = "") String sort,
                        @RequestParam(defaultValue = "") String dir,
                        Model model, RedirectAttributes redirect) {
        String userId = userId(authentication);

        String shown;
        try {
            shown = fileService.nearestExistingPath(userId, path);
        } catch (IllegalArgumentException e) {
            shown = "";
        }
        if (!shown.equals(path)) {
            return backTo(redirect, shown);   // missing or tampered path: go somewhere valid
        }

        DriveView view = fileService.getView(userId, shown);
        if (from != null && to != null && from.isAfter(to)) {   // typed backwards: swap
            LocalDate t = from; from = to; to = t;
        }
        DriveFilter filter = new DriveFilter(q, type, within, from, to);
        HistoryPage<DriveItem> pg = pageOf(new DriveSort(sort, dir).apply(filter.apply(view.getItems())), page, size);
        long folderCount = view.getItems().stream().filter(DriveItem::isFolder).count();

        model.addAttribute("pg", pg);
        model.addAttribute("sort", new DriveSort(sort, dir));
        model.addAttribute("filter", filter);
        model.addAttribute("pageSizes", HistoryPage.SIZES);
        model.addAttribute("folderCount", folderCount);
        model.addAttribute("fileCount", view.getItems().size() - folderCount);
        // First page: every recent item as cards. Inside a folder: the table.
        model.addAttribute("recent", shown.isEmpty() ? fileService.getRecent(userId, Integer.MAX_VALUE) : List.of());
        model.addAttribute("trail", view.getTrail());
        model.addAttribute("locationName", view.getLocationName());
        model.addAttribute("current", shown);
        return "drive";
    }


    private static HistoryPage<DriveItem> pageOf(List<DriveItem> all, int page, int size) {
        int pageSize = HistoryPage.SIZES.contains(size) ? size : HistoryPage.DEFAULT_SIZE;
        int pages = Math.max(1, (all.size() + pageSize - 1) / pageSize);
        int current = Math.min(Math.max(page, 1), pages);
        int start = (current - 1) * pageSize;
        List<DriveItem> items = all.subList(start, Math.min(start + pageSize, all.size()));
        return new HistoryPage<>(items, current, pageSize, all.size(), pages);
    }

    @GetMapping("/share")
    public String sharePage(Authentication authentication,
                            @RequestParam(required = false) String file,
                            @RequestParam(required = false) String folder,
                            @RequestParam(defaultValue = "") String path,
                            Model model, RedirectAttributes redirect) {
        String userId = userId(authentication);
        DriveItem target = shareService.describeTarget(userId, file, folder);
        if (target == null) {
            redirect.addFlashAttribute("error", "Nothing to share there.");
            return backTo(redirect, path);
        }
        model.addAttribute("target", target);
        model.addAttribute("recipients", userService.otherUsers(userId));
        model.addAttribute("back", path);
        return "share";
    }

    @PostMapping("/share")
    public String share(Authentication authentication,
                        @RequestParam(required = false) String file,
                        @RequestParam(required = false) String folder,
                        @RequestParam(defaultValue = "") String recipientId,
                        @RequestParam(defaultValue = "") String path,
                        RedirectAttributes redirect) {
        String error = shareService.share(userId(authentication), file, folder, recipientId);
        if (error == null) {
            redirect.addFlashAttribute("notice", "Queued for sharing.");
            return backTo(redirect, path);
        }
        redirect.addFlashAttribute("error", error);
        if (file != null && !file.isBlank()) {
            redirect.addAttribute("file", file);
        } else if (folder != null) {
            redirect.addAttribute("folder", folder);
        }
        if (!path.isBlank()) {
            redirect.addAttribute("path", path);
        }
        return "redirect:" + Area.base() + "/drive/share";
    }
    /* ------------------------------------------------------------ share several items */

    /** The page that asks who to share the ticked files and folders with. */
    @GetMapping("/share-selected")
    public String shareSelectedPage(Authentication authentication, HttpServletRequest request,
                                    @RequestParam(defaultValue = "") String path,
                                    Model model, RedirectAttributes redirect) {
        String userId = userId(authentication);
        List<String> files = values(request, "files");
        List<String> folders = values(request, "folders");
        if (files.size() + folders.size() > ShareService.MAX_BATCH) {
            redirect.addFlashAttribute("error", "Select at most " + ShareService.MAX_BATCH + " items at once.");
            return backTo(redirect, path);
        }
        List<DriveItem> targets = new ArrayList<>();
        int skipped = 0;
        for (String file : new LinkedHashSet<>(files)) {
            DriveItem item = shareService.describeTarget(userId, file, null);
            if (item == null) skipped++; else targets.add(item);
        }
        for (String folder : new LinkedHashSet<>(folders)) {
            DriveItem item = shareService.describeTarget(userId, null, folder);
            if (item == null) skipped++; else targets.add(item);
        }
        if (targets.isEmpty()) {
            redirect.addFlashAttribute("error", "Nothing to share there.");
            return backTo(redirect, path);
        }
        model.addAttribute("targets", targets);
        model.addAttribute("skipped", skipped);
        model.addAttribute("recipients", userService.otherUsers(userId));
        model.addAttribute("back", path);
        return "share-selected";
    }

    /** Shares every ticked item with one person: one share and one event file per item. */
    @PostMapping("/share-selected")
    public String shareSelected(Authentication authentication, HttpServletRequest request,
                                @RequestParam(defaultValue = "") String recipientId,
                                @RequestParam(defaultValue = "") String path, RedirectAttributes redirect) {
        ShareService.Batch result = shareService.shareMany(userId(authentication),
                values(request, "files"), values(request, "folders"), recipientId);
        int queued = result.queued();
        if (queued > 0) {
            redirect.addFlashAttribute("notice", "Queued " + queued + (queued == 1 ? " item" : " items") + " for sharing.");
        }
        List<String> problems = result.problems();
        if (!problems.isEmpty()) {
            int n = problems.size();
            String shown = String.join(" ", problems.subList(0, Math.min(3, n)));
            redirect.addFlashAttribute("error", (queued == 0 && n == 1 ? "" : n + (n == 1 ? " item" : " items") + " could not be shared. ")
                    + shown + (n > 3 ? " (and " + (n - 3) + " more)" : ""));
        } else if (queued == 0) {
            redirect.addFlashAttribute("error", "Nothing was selected.");
        }
        return backTo(redirect, path);
    }

    @PostMapping("/files")
    public String uploadFiles(Authentication authentication, HttpServletRequest request,
                              @RequestParam(name = "files", required = false) List<MultipartFile> files,
                              @RequestParam(defaultValue = "") String parentKey,
                              RedirectAttributes redirect) {
        try {
            int count = fileService.uploadFiles(files, userId(authentication), request.getRemoteAddr(), parentKey);
            redirect.addFlashAttribute("notice", count + (count == 1 ? " file uploaded." : " files uploaded."));
        } catch (IllegalArgumentException e) {
            redirect.addFlashAttribute("error", e.getMessage());
        } catch (IOException e) {
            log.error("File upload failed", e);
            redirect.addFlashAttribute("error", "Upload failed. Please try again.");
        }
        return backTo(redirect, parentKey);
    }

    @PostMapping("/folder")
    public String uploadFolder(Authentication authentication, HttpServletRequest request,
                               @RequestParam(name = "files", required = false) List<MultipartFile> files,
                               @RequestParam(defaultValue = "") String parentKey,
                               RedirectAttributes redirect) {
        try {
            int count = fileService.uploadFolder(files, userId(authentication), request.getRemoteAddr(), parentKey);
            redirect.addFlashAttribute("notice", "Folder uploaded (" + count + (count == 1 ? " file)." : " files)."));
        } catch (IllegalArgumentException e) {
            redirect.addFlashAttribute("error", e.getMessage());
        } catch (IOException e) {
            log.error("Folder upload failed", e);
            redirect.addFlashAttribute("error", "Upload failed. Please try again.");
        }
        return backTo(redirect, parentKey);
    }

    /* ---------------------------------------------------------------- download */

   @GetMapping("/download/{uploadId}")
    public ResponseEntity<Resource> download(
            Authentication authentication,
            @PathVariable String uploadId) {

        String userId = userId(authentication);

        try {
            FileService.Download file = fileService.downloadFile(uploadId, userId);

            return ResponseEntity.ok()
                    .contentType(mediaTypeOf(file.contentType()))
                    .header(HttpHeaders.CONTENT_DISPOSITION, attachment(file.fileName()))
                    .body(file.resource());

        } catch (IOException e) {
            log.error("Download failed: uploadId={}, userId={}", uploadId, userId, e);
            return ResponseEntity.notFound().build();
        }
    }
    @GetMapping("/download-folder")
    public void downloadFolder(Authentication authentication, @RequestParam String path,
                               HttpServletResponse response) throws IOException {
        String userId = userId(authentication);
        FileService.FolderZip zip;
        try {
            zip = fileService.prepareFolderZip(userId, path);
        } catch (IllegalArgumentException | IOException e) {
            response.sendError(HttpServletResponse.SC_NOT_FOUND);
            return;
        }
                response.setContentType("application/zip");
        response.setHeader(HttpHeaders.CONTENT_DISPOSITION, attachment(zip.zipName() + ".zip"));
        fileService.writeZip(zip, response.getOutputStream());
    }

         static MediaType mediaTypeOf(String type) {
        if (type == null || type.isBlank()) return MediaType.APPLICATION_OCTET_STREAM;
        try {
            MediaType mediaType = MediaType.parseMediaType(type);
            return mediaType.isWildcardType() || mediaType.isWildcardSubtype()
                    ? MediaType.APPLICATION_OCTET_STREAM : mediaType;
        } catch (InvalidMediaTypeException e) {
            return MediaType.APPLICATION_OCTET_STREAM;
        }
    }

    /* ------------------------------------------------------------------ delete */

    @PostMapping("/delete/{uploadId}")
    public String deleteFile(Authentication authentication,
                             @PathVariable String uploadId, RedirectAttributes redirect) {
        String location = fileService.deleteFile(uploadId, userId(authentication));
        if (location == null) {
            redirect.addFlashAttribute("error", "File not found.");
            return backTo(redirect, "");
        }
        redirect.addFlashAttribute("notice", "File deleted.");
        return backTo(redirect, location);
    }

    @PostMapping("/delete-folder")
    public String deleteFolder(Authentication authentication,
                               @RequestParam String path, RedirectAttributes redirect) {
                try {
            String userId = userId(authentication);
            int removed = fileService.deleteFolder(userId, path);
            if (removed > 0) {
                redirect.addFlashAttribute("notice",
                        "Folder deleted (" + removed + (removed == 1 ? " file" : " files") + " removed).");
            } else {
                redirect.addFlashAttribute("error", "Folder not found.");
            }
        } catch (IllegalArgumentException e) {
            redirect.addFlashAttribute("error", e.getMessage());
        }
        return backTo(redirect, FileService.parentOf(path));
    }

    /**
     * Deletes every ticked file and folder. The values are read from the request directly because Spring would
     * split a single folder name that contains a comma into two.
     */
    @PostMapping("/delete-selected")
    public String deleteSelected(Authentication authentication, HttpServletRequest request,
                                 @RequestParam(defaultValue = "") String path, RedirectAttributes redirect) {
        String userId = userId(authentication);
        int deleted = 0;
        int failed = 0;
        for (String uploadId : values(request, "files")) {
            if (fileService.deleteFile(uploadId, userId) != null) deleted++;
            else failed++;
        }
        for (String folder : values(request, "folders")) {
            try {
                if (fileService.deleteFolder(userId, folder) > 0) deleted++;
                else failed++;
            } catch (IllegalArgumentException e) {
                failed++;
            }
        }
        if (deleted > 0) {
            redirect.addFlashAttribute("notice", "Deleted " + deleted + (deleted == 1 ? " item." : " items."));
        }
        if (failed > 0) {
            redirect.addFlashAttribute("error", failed + (failed == 1 ? " item" : " items") + " could not be deleted.");
        } else if (deleted == 0) {
            redirect.addFlashAttribute("error", "Nothing was selected.");
        }
        return backTo(redirect, path);
    }

    private static List<String> values(HttpServletRequest request, String name) {
        String[] values = request.getParameterValues(name);
        return values == null ? List.of() : Arrays.asList(values);
    }

    /* ----------------------------------------------------------------- helpers */

    private String userId(Authentication authentication) {
        User user = userService.findByUsername(authentication.getName());
        if (user == null) {
            throw new AccessDeniedException("Unknown account");
        }
        return user.getUserId();
    }

    static String attachment(String fileName) {
        return ContentDisposition.attachment().filename(fileName, StandardCharsets.UTF_8).build().toString();
    }

    private static String backTo(RedirectAttributes redirect, String location) {
        if (location != null && !location.isBlank()) {
            redirect.addAttribute("path", location);
        }
        return "redirect:" + Area.base() + "/drive";
    }
        @PostMapping("/upload")
    @ResponseBody
    public ResponseEntity<Map<String, String>> uploadOne(Authentication authentication, HttpServletRequest request,
                                                         @RequestParam("file") MultipartFile file,
                                                         @RequestParam(defaultValue = "") String parentKey,
                                                        @RequestParam(defaultValue = "false") boolean overwrite) {
        try {
            fileService.uploadOne(file, userId(authentication), request.getRemoteAddr(), parentKey, overwrite);
            return ResponseEntity.ok(Map.of("status", "ok"));
        } catch (IllegalArgumentException e) {
            String message = e.getMessage() == null ? "Upload failed." : e.getMessage();
            return ResponseEntity.badRequest().body(Map.of("error", message));
        } catch (IOException e) {
            log.error("Upload failed", e);
            return ResponseEntity.internalServerError().body(Map.of("error", "Upload failed. Please try again."));
        }
    }

    record UploadCheck(String parentKey, List<String> names) { }

    @PostMapping("/upload-check")
    @ResponseBody
    public Map<String, List<String>> uploadCheck(Authentication authentication, @RequestBody UploadCheck body) {
        try {
            List<String> names = body.names() == null ? List.of() : body.names();
            return Map.of("conflicts", fileService.findConflicts(userId(authentication),
                    body.parentKey() == null ? "" : body.parentKey(), names));
        } catch (IllegalArgumentException e) {
            return Map.of("conflicts", List.of());      // the upload itself will report the real problem
        }
    }
}
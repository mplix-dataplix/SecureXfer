package com.example.my_drive.controller;

import com.example.my_drive.model.Crumb;
import com.example.my_drive.model.DriveItem;
import com.example.my_drive.model.DriveView;
import com.example.my_drive.model.User;
import com.example.my_drive.service.FileService;
import com.example.my_drive.service.ShareService;
import com.example.my_drive.service.UserService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.io.Resource;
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
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseBody;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

@Controller
@RequestMapping({"/user/drive", "/admin/drive"})
public class DriveController {

    private static final Logger log = LoggerFactory.getLogger(DriveController.class);
    private static final String OUT = "out";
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
    public String drive(Authentication authentication, HttpServletRequest request,
                        @RequestParam(defaultValue = "") String path,
                        Model model, RedirectAttributes redirect) {
        String userId = userId(authentication);

        if (OUT.equals(path)) {                       // the virtual "out" folder: items shared with me
            model.addAttribute("inOut", true);
            model.addAttribute("outItems", shareService.getReceived(userId));
            model.addAttribute("items", List.of());
            model.addAttribute("crumbs", List.of(new Crumb("My files", ""), new Crumb(OUT, OUT)));
            model.addAttribute("locationName", OUT);
            model.addAttribute("current", OUT);
            return "drive";
        }

        String shown;
        try {
            shown = fileService.nearestExistingPath(userId, path);
        } catch (IllegalArgumentException e) {
            shown = "";
        }
        if (!shown.equals(path)) {
            return backTo(request, redirect, shown);   // missing or tampered path: go somewhere valid
        }

        DriveView view = fileService.getView(userId, shown);
        List<DriveItem> items = new ArrayList<>(view.getItems());
        if (shown.isEmpty()) {
            items.add(Math.min(1, items.size()), outFolder(shareService.getReceived(userId).size()));
        }
        model.addAttribute("inOut", false);
        model.addAttribute("items", items);
        model.addAttribute("crumbs", view.getCrumbs());
        model.addAttribute("locationName", view.getLocationName());
        model.addAttribute("current", shown);
        return "drive";
    }

    private static DriveItem outFolder(int count) {
        DriveItem item = new DriveItem();
        item.setSystem(true);
        item.setFolder(true);
        item.setName(OUT);
        item.setPath(OUT);
        item.setFileCount(count);
        item.setSizeText("-");
        item.setTypeText("Folder");
        item.setUploadedText("-");
        item.setIpAddress("-");
        return item;
    }
        @GetMapping("/share")
    public String sharePage(Authentication authentication, HttpServletRequest request,
                            @RequestParam(required = false) Long file,
                            @RequestParam(required = false) String folder,
                            @RequestParam(defaultValue = "") String path,
                            Model model, RedirectAttributes redirect) {
        String userId = userId(authentication);
        DriveItem target = shareService.describeTarget(userId, file, folder);
        if (target == null) {
            redirect.addFlashAttribute("error", "Nothing to share there.");
            return backTo(request, redirect, path);
        }
        model.addAttribute("target", target);
        model.addAttribute("recipients", userService.otherUsers(userId));
        model.addAttribute("back", path);
        return "share";
    }

        /* ---------------------------------------------------- downloads from "out" */

    @GetMapping("/out/download/{shareId}")
    public ResponseEntity<Resource> downloadShared(Authentication authentication, @PathVariable long shareId) {
        try {
            FileService.Download file = shareService.downloadShared(shareId, userId(authentication));
            return ResponseEntity.ok()
                    .contentType(mediaTypeOf(file.contentType()))
                    .header(HttpHeaders.CONTENT_DISPOSITION, attachment(file.fileName()))
                    .body(file.resource());
        } catch (IOException e) {
            return ResponseEntity.notFound().build();
        }
    }

    @GetMapping("/out/download-folder/{shareId}")
    public void downloadSharedFolder(Authentication authentication, @PathVariable long shareId,
                                     HttpServletResponse response) throws IOException {
        ShareService.SharedZip shared;
        try {
            shared = shareService.prepareSharedZip(shareId, userId(authentication));
        } catch (IOException e) {
            response.sendError(HttpServletResponse.SC_NOT_FOUND);
            return;
        }
        response.setContentType("application/zip");
        response.setHeader(HttpHeaders.CONTENT_DISPOSITION, attachment(shared.zip().zipName() + ".zip"));
        fileService.writeZip(shared.zip(), shared.ownerId(), response.getOutputStream());
    }
    @PostMapping("/share")
    public String share(Authentication authentication, HttpServletRequest request,
                        @RequestParam(required = false) Long file,
                        @RequestParam(required = false) String folder,
                        @RequestParam(defaultValue = "") String recipientId,
                        @RequestParam(defaultValue = "") String path,
                        RedirectAttributes redirect) {
        String error = shareService.share(userId(authentication), file, folder, recipientId);
        if (error == null) {
            redirect.addFlashAttribute("notice", "Queued for sharing. You can follow it under Upload history.");
            return backTo(request, redirect, path);
        }
        redirect.addFlashAttribute("error", error);
        if (file != null) {
            redirect.addAttribute("file", file);
        } else if (folder != null) {
            redirect.addAttribute("folder", folder);
        }
        if (!path.isBlank()) {
            redirect.addAttribute("path", path);
        }
        return "redirect:" + (request.getServletPath().startsWith("/admin") ? "/admin" : "/user") + "/drive/share";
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
        return backTo(request, redirect, parentKey);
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
        return backTo(request, redirect, parentKey);
    }

    /* ---------------------------------------------------------------- download */

   @GetMapping("/download/{uploadId}")
    public ResponseEntity<Resource> download(
            Authentication authentication,
            @PathVariable long uploadId) {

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
        fileService.writeZip(zip, userId, response.getOutputStream());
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
    public String deleteFile(Authentication authentication, HttpServletRequest request,
                             @PathVariable long uploadId, RedirectAttributes redirect) {
        String location = fileService.deleteFile(uploadId, userId(authentication));
        if (location == null) {
            redirect.addFlashAttribute("error", "File not found.");
            return backTo(request, redirect, "");
        }
        redirect.addFlashAttribute("notice", "File deleted.");
        return backTo(request, redirect, location);
    }

    @PostMapping("/delete-folder")
    public String deleteFolder(Authentication authentication, HttpServletRequest request,
                               @RequestParam String path, RedirectAttributes redirect) {
                try {
            String userId = userId(authentication);
            int removed = fileService.deleteFolder(userId, path);
            if (removed > 0) {
                shareService.removeFolderShares(userId, path);
                redirect.addFlashAttribute("notice",
                        "Folder deleted (" + removed + (removed == 1 ? " file" : " files") + " removed).");
            } else {
                redirect.addFlashAttribute("error", "Folder not found.");
            }
        } catch (IllegalArgumentException e) {
            redirect.addFlashAttribute("error", e.getMessage());
        }
        return backTo(request, redirect, FileService.parentOf(path));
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

    private static String backTo(HttpServletRequest request, RedirectAttributes redirect, String location) {
        if (location != null && !location.isBlank()) {
            redirect.addAttribute("path", location);
        }
        return "redirect:" + (request.getServletPath().startsWith("/admin") ? "/admin" : "/user") + "/drive";
    }
        @PostMapping("/upload")
    @ResponseBody
    public ResponseEntity<Map<String, String>> uploadOne(Authentication authentication, HttpServletRequest request,
                                                         @RequestParam("file") MultipartFile file,
                                                         @RequestParam(defaultValue = "") String parentKey,
                                                         @RequestParam(defaultValue = "") String newFolderId) {
        try {
            fileService.uploadOne(file, userId(authentication), request.getRemoteAddr(), parentKey, newFolderId);
            return ResponseEntity.ok(Map.of("status", "ok"));
        } catch (IllegalArgumentException e) {
            String message = e.getMessage() == null ? "Upload failed." : e.getMessage();
            return ResponseEntity.badRequest().body(Map.of("error", message));
        } catch (IOException e) {
            log.error("Upload failed", e);
            return ResponseEntity.internalServerError().body(Map.of("error", "Upload failed. Please try again."));
        }
    }
}
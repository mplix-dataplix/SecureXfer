package com.example.my_drive.service;

import com.example.my_drive.dao.FileDAO;
import com.example.my_drive.dao.ShareDAO;
import com.example.my_drive.dao.ShareDAO.HistoryFilter;
import com.example.my_drive.dao.ShareDAO.ShareKey;
import com.example.my_drive.dao.UserDAO;
import com.example.my_drive.model.DriveItem;
import com.example.my_drive.model.FileUpload;
import com.example.my_drive.model.HistoryPage;
import com.example.my_drive.model.ShareItem;
import com.example.my_drive.model.Stamp;
import com.example.my_drive.model.User;
import com.example.my_drive.service.ShareEventStore.ShareEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * Sharing, on top of the two audit tables:
 *   files  - one row per saved file (upload_timestamp is its key)
 *   shares - one row per sharing operation (a folder is ONE row), linked to files by upload_timestamp
 */
@Service
public class ShareService {

    private static final Logger log = LoggerFactory.getLogger(ShareService.class);
    private static final int EXPORT_LIMIT = 50_000;   // safety cap for CSV exports

    private final ShareDAO shareDAO;
    private final FileDAO fileDAO;
    private final UserDAO userDAO;
    private final FileService fileService;
    private final ShareQueue shareQueue;
    private final ShareEventStore eventStore;

    public ShareService(ShareDAO shareDAO, FileDAO fileDAO, UserDAO userDAO,
                        FileService fileService, ShareQueue shareQueue, ShareEventStore eventStore) {
        this.shareDAO = shareDAO;
        this.fileDAO = fileDAO;
        this.userDAO = userDAO;
        this.fileService = fileService;
        this.shareQueue = shareQueue;
        this.eventStore = eventStore;
    }

    /** "" for an unknown account: no row has an empty username, so every query comes back empty. */
    private String nameOf(String userId) {
        User user = userDAO.findById(userId);
        return user == null ? "" : user.getUsername();
    }

    /** What is about to be shared (checked to be yours), or null. */
    public DriveItem describeTarget(String ownerId, String file, String folder) {
        try {
            if (file != null && !file.isBlank()) {
                LocalDateTime stamp = Stamp.parse(file);
                FileUpload f = stamp == null ? null : fileDAO.findByUploadedByAndTimestamp(nameOf(ownerId), stamp);
                if (f == null) return null;
                DriveItem item = new DriveItem();
                item.setFolder(false);
                item.setName(FileService.fileNameOf(f.getFilename()));
                item.setUploadId(Stamp.text(f.getUploadTimestamp()));
                return item;
            }
            if (folder != null && !folder.isBlank()) {
                FileService.FolderZip zip = fileService.prepareFolderZip(ownerId, folder);
                DriveItem item = new DriveItem();
                item.setFolder(true);
                item.setName(zip.zipName());
                item.setPath(folder);
                return item;
            }
        } catch (IllegalArgumentException | IOException e) {
            return null;
        }
        return null;
    }

    /**
     * Saves the share as QUEUED and hands it to the background worker, which marks it SHARED.
     * Returns an error message, or null when the share was accepted.
     */
    public String share(String ownerId, String file, String folder, String recipientId) {
        if (recipientId == null || recipientId.isBlank()) return "Choose who to share with.";
        if (recipientId.equals(ownerId)) return "You can't share with yourself.";
        User owner = userDAO.findById(ownerId);
        User recipient = userDAO.findById(recipientId);
        if (owner == null) return "Unknown account.";
        if (recipient == null) return "That account no longer exists.";
        if (!recipient.isEnabled()) return "That account is disabled, so nothing can be shared with it.";

        boolean hasFile = file != null && !file.isBlank();
        boolean hasFolder = folder != null && !folder.isBlank();
        if (hasFile == hasFolder) return "Nothing to share.";          // neither, or both

        try {
            LocalDateTime stamp;
            String path;
            if (hasFile) {
                LocalDateTime fileStamp = Stamp.parse(file);
                FileUpload f = fileStamp == null ? null
                        : fileDAO.findByUploadedByAndTimestamp(owner.getUsername(), fileStamp);
                if (f == null) return "File not found.";
                if (!fileService.isOnDisk(f)) return "That file is missing on disk, so it can't be shared.";
                stamp = f.getUploadTimestamp();
                path = f.getFilename();
            } else {
                FileService.FolderZip zip = fileService.prepareFolderZip(ownerId, folder);   // must exist and be yours
                if (!zip.files().stream().allMatch(fileService::isOnDisk)) return "A file in that folder is missing on disk.";
                // ONE row for the whole folder, linked to the oldest file inside it
                stamp = zip.files().stream().map(FileUpload::getUploadTimestamp).min(LocalDateTime::compareTo).orElseThrow();
                path = zip.folderPath();
            }
            // 1) the share row (unique: a second click or tab is "Already shared")
            shareDAO.create(owner.getUsername(), recipient.getUsername(), stamp, path);
            // 2) the event file. If it cannot be written the row is removed again: no event, no share.
            String eventName;
            try {
                String destination = fileService.accountPaths(recipient.getUsername())[1];
                eventName = eventStore.write(new ShareEvent(path, destination, owner.getUsername(),
                        OffsetDateTime.now().truncatedTo(java.time.temporal.ChronoUnit.MILLIS))).getFileName().toString();
            } catch (IOException | RuntimeException e) {
                log.error("Share event of {} to {} could not be written", path, recipient.getUsername(), e);
                shareDAO.deleteQueued(recipient.getUsername(), path);
                return "Could not record the share. Please try again.";
            }
            // 3) the background copy
            shareQueue.submit(recipient.getUsername(), path, eventName);
            return null;
        } catch (DuplicateKeyException e) {
            return "Already shared with that person.";
        } catch (DataIntegrityViolationException e) {
            return "Could not share. The item or account may no longer exist.";
        } catch (IllegalArgumentException | IOException e) {
            return "Folder not found.";
        }
    }

    //multiple files or folders
    
    public static final int MAX_BATCH = 100;
    public record Batch(int queued, List<String> problems) { }

    public Batch shareMany(String ownerId, List<String> files, List<String> folders, String recipientId) {
        Set<String> fileIds = clean(files);
        Set<String> folderPaths = clean(folders);
        if (fileIds.size() + folderPaths.size() > MAX_BATCH) {
            return new Batch(0, List.of("Select at most " + MAX_BATCH + " items at once."));
        }
        String problem = recipientProblem(ownerId, recipientId);      // the same for every item, so said once
        if (problem != null) return new Batch(0, List.of(problem));

        List<String> problems = new ArrayList<>();
        int queued = 0;
        for (String id : fileIds) {
            String error = shareOne(ownerId, id, null, recipientId, problems);
            if (error == null) queued++;
        }
        for (String path : folderPaths) {
            String error = shareOne(ownerId, null, path, recipientId, problems);
            if (error == null) queued++;
        }
        return new Batch(queued, problems);
    }

    /** One item of a batch. Returns null when it was queued; otherwise adds "name: reason" to problems. */
    private String shareOne(String ownerId, String file, String folder, String recipientId, List<String> problems) {
        String label = "An item";
        try {
            DriveItem item = describeTarget(ownerId, file, folder);
            if (item != null) label = item.getName();
            String error = share(ownerId, file, folder, recipientId);
            if (error != null) problems.add(label + ": " + error);
            return error;
        } catch (RuntimeException e) {
            log.error("Sharing {} failed unexpectedly", label, e);
            String error = "Could not be shared.";
            problems.add(label + ": " + error);
            return error;
        }
    }

    private static Set<String> clean(List<String> values) {
        Set<String> out = new LinkedHashSet<>();
        if (values != null) values.stream().filter(v -> v != null && !v.isBlank()).forEach(out::add);
        return out;
    }

    private String recipientProblem(String ownerId, String recipientId) {
        if (recipientId == null || recipientId.isBlank()) return "Choose who to share with.";
        if (recipientId.equals(ownerId)) return "You can't share with yourself.";
        if (userDAO.findById(ownerId) == null) return "Unknown account.";
        User recipient = userDAO.findById(recipientId);
        if (recipient == null) return "That account no longer exists.";
        if (!recipient.isEnabled()) return "That account is disabled, so nothing can be shared with it.";
        return null;
    }

    /* ------------------------------------------------ history pages */

    /** Admin report: every share on the system (names and times only), newest first. */
    public HistoryPage<ShareItem> getReportPage(LocalDate from, LocalDate to, String person, String within,
                                                String sort, String dir, int page, int size) {
        HistoryFilter f = filter(from, to, person, within, null, sort, dir);
        int sz = safeSize(size);
        int total = shareDAO.countAll(f);
        int totalPages = totalPages(total, sz);
        int p = clamp(page, totalPages);
        return new HistoryPage<>(format(shareDAO.findAllPage(f, sz, (p - 1) * sz)), p, sz, total, totalPages);
    }

    public List<ShareItem> getReportForExport(LocalDate from, LocalDate to, String person, String within,
                                              List<String> ids, String sort, String dir) {
        return format(shareDAO.findAllPage(filter(from, to, person, within, ids, sort, dir), EXPORT_LIMIT, 0));
    }

    private static HistoryFilter filter(LocalDate from, LocalDate to, String person, String within,
                                        List<String> ids, String sort, String dir) {
        if (from != null && to != null && from.isAfter(to)) {   // user typed them backwards
            LocalDate t = from; from = to; to = t;
        }
        LocalDateTime start = from == null ? null : from.atStartOfDay();
        Long seconds = withinSeconds(within);
        if (seconds != null) {                                  // "last hour", "last 7 days" ...: just a later start
            LocalDateTime cutoff = LocalDateTime.now().minusSeconds(seconds);
            if (start == null || cutoff.isAfter(start)) start = cutoff;
        }
        return new HistoryFilter(
                start,
                to == null ? null : to.plusDays(1).atStartOfDay(),   // end date is inclusive
                person,
                cleanIds(ids),
                sortKey(sort),
                sortDir(dir));
    }

    private static List<ShareKey> cleanIds(List<String> ids) {
        if (ids == null) return null;
        List<ShareKey> clean = ids.stream().map(ShareKey::parse).filter(Objects::nonNull).distinct().limit(1_000).toList();
        return clean.isEmpty() ? null : clean;
    }

    public static String sortKey(String sort) {
        return sort == null || sort.isBlank() ? "date" : sort.trim().toLowerCase();
    }

    public static String sortDir(String dir) {
        return "asc".equalsIgnoreCase(dir) ? "asc" : "desc";
    }

    /** The "Time" filter: only these values are accepted; anything else means any time. */
    private static Long withinSeconds(String within) {
        if (within == null) return null;
        return switch (within) {
            case "1h"  -> 3_600L;
            case "6h"  -> 21_600L;
            case "1d"  -> 86_400L;
            case "7d"  -> 604_800L;
            case "30d" -> 2_592_000L;
            default    -> null;
        };
    }

    private static int safeSize(int size) {
        return HistoryPage.SIZES.contains(size) ? size : HistoryPage.DEFAULT_SIZE;
    }

    private static int totalPages(int total, int size) {
        return Math.max(1, (total + size - 1) / size);
    }

    private static int clamp(int page, int totalPages) {
        return Math.min(Math.max(page, 1), totalPages);
    }

    private static List<ShareItem> format(List<ShareItem> items) {
        for (ShareItem s : items) {
            s.setFileName(FileService.fileNameOf(s.getSourcePath()));
            s.setSizeText(FileService.humanSize(s.getFileSize()));
            s.setSharedText(FileService.whenText(s.getSharedAt()));
        }
        return items;
    }
}
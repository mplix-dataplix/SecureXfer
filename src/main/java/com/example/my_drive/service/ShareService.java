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
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Objects;

/**
 * Sharing, on top of the two audit tables:
 *   files  - one row per saved file (upload_timestamp is its key)
 *   shares - one row per sharing operation (a folder is ONE row), linked to files by upload_timestamp
 */
@Service
public class ShareService {

    private static final int EXPORT_LIMIT = 50_000;   // safety cap for CSV exports

    private final ShareDAO shareDAO;
    private final FileDAO fileDAO;
    private final UserDAO userDAO;
    private final FileService fileService;
    private final ShareQueue shareQueue;

    public ShareService(ShareDAO shareDAO, FileDAO fileDAO, UserDAO userDAO,
                        FileService fileService, ShareQueue shareQueue) {
        this.shareDAO = shareDAO;
        this.fileDAO = fileDAO;
        this.userDAO = userDAO;
        this.fileService = fileService;
        this.shareQueue = shareQueue;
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

        try {
            LocalDateTime stamp;
            String path;
            if (file != null && !file.isBlank()) {
                LocalDateTime fileStamp = Stamp.parse(file);
                FileUpload f = fileStamp == null ? null
                        : fileDAO.findByUploadedByAndTimestamp(owner.getUsername(), fileStamp);
                if (f == null) return "File not found.";
                stamp = f.getUploadTimestamp();
                path = f.getFilename();
            } else if (folder != null && !folder.isBlank()) {
                FileService.FolderZip zip = fileService.prepareFolderZip(ownerId, folder);   // must exist and be yours
                // ONE row for the whole folder, linked to the oldest file inside it
                stamp = zip.files().stream().map(FileUpload::getUploadTimestamp).min(LocalDateTime::compareTo).orElseThrow();
                path = zip.folderPath();
            } else {
                return "Nothing to share.";
            }
            shareDAO.create(owner.getUsername(), recipient.getUsername(), stamp, path);
            shareQueue.submit(recipient.getUsername(), path);
            return null;
        } catch (DuplicateKeyException e) {
            return "Already shared with that person.";
        } catch (DataIntegrityViolationException e) {
            return "Could not share. The item or account may no longer exist.";
        } catch (IllegalArgumentException | IOException e) {
            return "Folder not found.";
        }
    }

    public List<ShareItem> getReceived(String userId) {
        return format(shareDAO.findReceived(nameOf(userId)));
    }

    public List<ShareItem> getSent(String userId) {
        return format(shareDAO.findSent(nameOf(userId)));
    }

    public boolean unshare(String shareId, String ownerId) {
        ShareKey key = ShareKey.parse(shareId);
        return key != null && shareDAO.deleteByKeyAndSender(key, nameOf(ownerId)) == 1;
    }

    /** Sender or recipient of a file share only. */
    public FileService.Download downloadShared(String shareId, String userId) throws IOException {
        ShareKey key = ShareKey.parse(shareId);
        ShareItem ref = key == null ? null : shareDAO.findAccessible(key, nameOf(userId));
        if (ref == null || ref.isFolder()) throw new IOException("Share not found");
        FileUpload file = fileDAO.findByUploadedByAndTimestamp(ref.getOwnerName(), ref.getSharedAt());
        if (file == null) throw new IOException("Share not found");
        return fileService.downloadSharedFile(file);
    }

    /** Sender or recipient of a folder share only. Everything under the folder, read from the sender's files. */
    public FileService.FolderZip prepareSharedZip(String shareId, String userId) throws IOException {
        ShareKey key = ShareKey.parse(shareId);
        ShareItem ref = key == null ? null : shareDAO.findAccessible(key, nameOf(userId));
        if (ref == null || !ref.isFolder()) throw new IOException("Share not found");
        return fileService.folderOf(ref.getOwnerName(), ref.getSourcePath());
    }

    /* ------------------------------------------------ history pages */

    public HistoryPage<ShareItem> getReceivedPage(String userId, LocalDate from, LocalDate to,
                                                  String sender, String within, String sort, String dir, int page, int size) {
        String me = nameOf(userId);
        HistoryFilter f = filter(from, to, sender, within, null, sort, dir);
        int sz = safeSize(size);
        int total = shareDAO.countReceived(me, f);
        int totalPages = totalPages(total, sz);
        int p = clamp(page, totalPages);
        return new HistoryPage<>(format(shareDAO.findReceivedPage(me, f, sz, (p - 1) * sz)), p, sz, total, totalPages);
    }

    public HistoryPage<ShareItem> getSentPage(String userId, LocalDate from, LocalDate to,
                                              String recipient, String within, String sort, String dir, int page, int size) {
        String me = nameOf(userId);
        HistoryFilter f = filter(from, to, recipient, within, null, sort, dir);
        int sz = safeSize(size);
        int total = shareDAO.countSent(me, f);
        int totalPages = totalPages(total, sz);
        int p = clamp(page, totalPages);
        return new HistoryPage<>(format(shareDAO.findSentPage(me, f, sz, (p - 1) * sz)), p, sz, total, totalPages);
    }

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

    public List<ShareItem> getSentForExport(String userId, LocalDate from, LocalDate to,
                                            String recipient, String within, List<String> ids, String sort, String dir) {
        return format(shareDAO.findSentPage(nameOf(userId), filter(from, to, recipient, within, ids, sort, dir), EXPORT_LIMIT, 0));
    }

    public List<ShareItem> getReceivedForExport(String userId, LocalDate from, LocalDate to,
                                                String sender, String within, List<String> ids, String sort, String dir) {
        return format(shareDAO.findReceivedPage(nameOf(userId), filter(from, to, sender, within, ids, sort, dir), EXPORT_LIMIT, 0));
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
            s.setFileName(s.isFolder() ? FileService.folderNameOf(s.getSourcePath()) : FileService.fileNameOf(s.getSourcePath()));
            s.setSizeText(s.isFolder() ? "Folder" : FileService.humanSize(s.getFileSize()));
            s.setSharedText(FileService.whenText(s.getSharedAt()));
        }
        return items;
    }
}
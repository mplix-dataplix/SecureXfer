package com.example.my_drive.service;

import com.example.my_drive.dao.FileDAO;
import com.example.my_drive.dao.ShareDAO;
import com.example.my_drive.model.DriveItem;
import com.example.my_drive.model.FileUpload;
import com.example.my_drive.model.ShareItem;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import com.example.my_drive.dao.ShareDAO.HistoryFilter;
import com.example.my_drive.model.HistoryPage;
import java.time.LocalDate;
import java.io.IOException;
import java.util.List;
import java.util.Objects;

@Service
public class ShareService {

    public record SharedZip(FileService.FolderZip zip, String ownerId) { }

    private final ShareDAO shareDAO;
    private final FileDAO fileDAO;
    private final UserService userService;
    private final FileService fileService;
    private final ShareQueue shareQueue;

    public ShareService(ShareDAO shareDAO, FileDAO fileDAO, UserService userService,
                        FileService fileService, ShareQueue shareQueue) {
        this.shareDAO = shareDAO;
        this.fileDAO = fileDAO;
        this.userService = userService;
        this.fileService = fileService;
        this.shareQueue = shareQueue;
    }

       private static final int EXPORT_LIMIT = 50_000;   // safety cap for CSV exports

    /** What is about to be shared (checked to be yours), or null. */
    public DriveItem describeTarget(String ownerId, Long file, String folder) {
        try {
            if (file != null) {
                FileUpload f = fileDAO.findByUploadIdAndUserId(file, ownerId);
                if (f == null) return null;
                DriveItem item = new DriveItem();
                item.setFolder(false);
                item.setName(f.getFileName());
                item.setUploadId(f.getUploadId());
                return item;
            }
            if (folder != null && !folder.isBlank()) {
                FileService.FolderZip zip = fileService.prepareFolderZip(ownerId, folder);
                DriveItem item = new DriveItem();
                item.setFolder(true);
                item.setName(zip.zipName());
                item.setPath(fileService.normalizeKey(folder));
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
    public String share(String ownerId, Long file, String folder, String recipientId) {
        if (recipientId == null || recipientId.isBlank()) return "Choose who to share with.";
        if (recipientId.equals(ownerId)) return "You can't share with yourself.";
        if (!userService.exists(recipientId)) return "That account no longer exists.";

        try {
            long shareId;
            if (file != null) {
                FileUpload f = fileDAO.findByUploadIdAndUserId(file, ownerId);
                if (f == null) return "File not found.";
                shareId = shareDAO.createFile(ownerId, recipientId, f.getUploadId(), f.getFileName());
            } else if (folder != null && !folder.isBlank()) {
                FileService.FolderZip zip = fileService.prepareFolderZip(ownerId, folder);   // must exist and be yours
                shareId = shareDAO.createFolder(ownerId, recipientId, fileService.normalizeKey(folder), zip.zipName());
            } else {
                return "Nothing to share.";
            }
            shareQueue.submit(shareId);
            return null;
        } catch (DuplicateKeyException e) {
            return retryFailedShare(ownerId, recipientId, file, folder) ? null : "Already shared with that person.";
        } catch (DataIntegrityViolationException e) {
            return "Could not share. The item or account may no longer exist.";
        } catch (IllegalArgumentException | IOException e) {
            return "Folder not found.";
        }
    }

    /** Sharing again after a failure re-queues the old share instead of reporting a duplicate. */
    private boolean retryFailedShare(String ownerId, String recipientId, Long file, String folder) {
        try {
            String key = file == null ? fileService.normalizeKey(folder) : null;
            Long shareId = shareDAO.reviveFailed(ownerId, recipientId, file, key);
            if (shareId == null) return false;
            shareQueue.submit(shareId);
            return true;
        } catch (IllegalArgumentException e) {
            return false;
        }
    }

    public List<ShareItem> getReceived(String userId) {
        return format(shareDAO.findReceived(userId));
    }

    public List<ShareItem> getSent(String userId) {
        return format(shareDAO.findSent(userId));
    }

    public boolean unshare(long shareId, String ownerId) {
        return shareDAO.deleteByIdAndOwner(shareId, ownerId) == 1;
    }

    /** Called after a folder is deleted: its shares (and those of its subfolders) end too. */
    public void removeFolderShares(String ownerId, String path) {
        String key;
        try {
            key = fileService.normalizeKey(path);
        } catch (IllegalArgumentException e) {
            return;
        }
        if (key.isEmpty()) return;
        for (ShareItem s : shareDAO.findFolderShares(ownerId)) {
            String k = s.getFolderKey();
            if (k != null && (k.equals(key) || k.startsWith(key + "/"))) {
                shareDAO.deleteByIdAndOwner(s.getShareId(), ownerId);
            }
        }
    }

    /** Sender or recipient of a file share only. */
    public FileService.Download downloadShared(long shareId, String userId) throws IOException {
        FileUpload file = fileDAO.findSharedFile(shareId, userId);
        if (file == null) throw new IOException("Share not found");
        return fileService.downloadSharedFile(file);
    }

    /** Sender or recipient of a folder share only. */
    public SharedZip prepareSharedZip(long shareId, String userId) throws IOException {
        ShareItem ref = shareDAO.findAccessible(shareId, userId);
        if (ref == null || !ref.isFolder()) throw new IOException("Share not found");
        try {
            return new SharedZip(fileService.prepareFolderZip(ref.getOwnerId(), ref.getFolderKey()), ref.getOwnerId());
        } catch (IllegalArgumentException e) {
            throw new IOException("Folder not available");
        }
    }



    public HistoryPage<ShareItem> getReceivedPage(String userId, LocalDate from, LocalDate to,
                                                String sender, String within, String sort, String dir, int page, int size) {
        HistoryFilter f = filter(from, to, sender, within, null, sort, dir);
        int sz = safeSize(size);
        int total = shareDAO.countReceived(userId, f);
        int totalPages = totalPages(total, sz);
        int p = clamp(page, totalPages);
        return new HistoryPage<>(format(shareDAO.findReceivedPage(userId, f, sz, (p - 1) * sz)),
                p, sz, total, totalPages);
    }

    public HistoryPage<ShareItem> getSentPage(String userId, LocalDate from, LocalDate to,
                                            String recipient, String within, String sort, String dir, int page, int size) {
        HistoryFilter f = filter(from, to, recipient, within, null, sort, dir);
        int sz = safeSize(size);
        int total = shareDAO.countSent(userId, f);
        int totalPages = totalPages(total, sz);
        int p = clamp(page, totalPages);
        return new HistoryPage<>(format(shareDAO.findSentPage(userId, f, sz, (p - 1) * sz)),
                p, sz, total, totalPages);
    }

    /** Admin report: every share on the system (names and times only), newest first. */
    public HistoryPage<ShareItem> getReportPage(LocalDate from, LocalDate to, String person, String within, String sort, String dir, int page, int size) {
        HistoryFilter f = filter(from, to, person, within, null, sort, dir);
        int sz = safeSize(size);
        int total = shareDAO.countAll(f);
        int totalPages = totalPages(total, sz);
        int p = clamp(page, totalPages);
        return new HistoryPage<>(format(shareDAO.findAllPage(f, sz, (p - 1) * sz)), p, sz, total, totalPages);
    }

    private static HistoryFilter filter(LocalDate from, LocalDate to, String person, String within, List<Long> ids, String sort, String dir) {
        if (from != null && to != null && from.isAfter(to)) {   // user typed them backwards
            LocalDate t = from; from = to; to = t;
        }
        return new HistoryFilter(
                from == null ? null : from.atStartOfDay(),
                to == null ? null : to.plusDays(1).atStartOfDay(),   // end date is inclusive
                person,
                withinSeconds(within),
                cleanIds(ids),
                sortKey(sort),
                sortDir(dir));
    }

    
    private static List<Long> cleanIds(List<Long> ids) {
        if (ids == null) return null;
        List<Long> clean = ids.stream().filter(Objects::nonNull).distinct().limit(1_000).toList();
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
     

    public List<ShareItem> getSentForExport(String userId, LocalDate from, LocalDate to,
                                            String recipient, String within, List<Long> ids, String sort, String dir) {
        return format(shareDAO.findSentPage(userId, filter(from, to, recipient, within, ids, sort, dir), EXPORT_LIMIT, 0));
    }

    public List<ShareItem> getReceivedForExport(String userId, LocalDate from, LocalDate to,
                                                String sender, String within, List<Long> ids, String sort, String dir) {
        return format(shareDAO.findReceivedPage(userId, filter(from, to, sender, within, ids, sort, dir), EXPORT_LIMIT, 0));
    }

    public List<ShareItem> getReportForExport(LocalDate from, LocalDate to, String person, String within, List<Long> ids, String sort, String dir) {
        return format(shareDAO.findAllPage(filter(from, to, person, within, ids, sort, dir), EXPORT_LIMIT, 0));
    }

    private static List<ShareItem> format(List<ShareItem> items) {
        for (ShareItem s : items) {
            s.setSizeText(s.isFolder() ? "Folder" : FileService.humanSize(s.getFileSize()));
            s.setSharedText(FileService.whenText(s.getSharedAt()));
        }
        return items;
    }
}
package com.example.my_drive.service;

import com.example.my_drive.dao.FileDAO;
import com.example.my_drive.dao.ShareDAO;
import com.example.my_drive.model.DriveItem;
import com.example.my_drive.model.FileUpload;
import com.example.my_drive.model.ShareItem;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.util.List;

@Service
public class ShareService {

    public record SharedZip(FileService.FolderZip zip, String ownerId) { }

    private final ShareDAO shareDAO;
    private final FileDAO fileDAO;
    private final UserService userService;
    private final FileService fileService;

    public ShareService(ShareDAO shareDAO, FileDAO fileDAO, UserService userService, FileService fileService) {
        this.shareDAO = shareDAO;
        this.fileDAO = fileDAO;
        this.userService = userService;
        this.fileService = fileService;
    }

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

    /** Returns an error message, or null on success. */
    public String share(String ownerId, Long file, String folder, String recipientId) {
        if (recipientId == null || recipientId.isBlank()) return "Choose who to share with.";
        if (recipientId.equals(ownerId)) return "You can't share with yourself.";
        if (!userService.exists(recipientId)) return "That account no longer exists.";

        try {
            if (file != null) {
                FileUpload f = fileDAO.findByUploadIdAndUserId(file, ownerId);
                if (f == null) return "File not found.";
                shareDAO.createFile(ownerId, recipientId, f.getUploadId(), f.getFileName());
            } else if (folder != null && !folder.isBlank()) {
                FileService.FolderZip zip = fileService.prepareFolderZip(ownerId, folder);   // must exist and be yours
                shareDAO.createFolder(ownerId, recipientId, fileService.normalizeKey(folder), zip.zipName());
            } else {
                return "Nothing to share.";
            }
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

    private static List<ShareItem> format(List<ShareItem> items) {
        for (ShareItem s : items) {
            s.setSizeText(s.isFolder() ? "Folder" : FileService.humanSize(s.getFileSize()));
            s.setSharedText(FileService.whenText(s.getSharedAt()));
        }
        return items;
    }
}
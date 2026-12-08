package com.example.my_drive.model;

import java.time.LocalDateTime;

public class ShareItem {

    private Long shareId;
    private boolean folder;
    private String fileName;        // file or folder name
    private long fileSize;
    private String username;        // the other person: recipient or sender
    private LocalDateTime sharedAt;
    private String sizeText;
    private String sharedText;
    private String ownerId;         // used for downloads only
    private String folderKey;       // used for downloads only
    private String status;          // QUEUED, SHARED or FAILED
    private String ownerName;       // admin report only: who shared it
    private String recipientName;   // admin report only: who received it

    public Long getShareId() { return shareId; }
    public void setShareId(Long shareId) { this.shareId = shareId; }
    public boolean isFolder() { return folder; }
    public void setFolder(boolean folder) { this.folder = folder; }
    public String getFileName() { return fileName; }
    public void setFileName(String fileName) { this.fileName = fileName; }
    public long getFileSize() { return fileSize; }
    public void setFileSize(long fileSize) { this.fileSize = fileSize; }
    public String getUsername() { return username; }
    public void setUsername(String username) { this.username = username; }
    public LocalDateTime getSharedAt() { return sharedAt; }
    public void setSharedAt(LocalDateTime sharedAt) { this.sharedAt = sharedAt; }
    public String getSizeText() { return sizeText; }
    public void setSizeText(String sizeText) { this.sizeText = sizeText; }
    public String getSharedText() { return sharedText; }
    public void setSharedText(String sharedText) { this.sharedText = sharedText; }
    public String getOwnerId() { return ownerId; }
    public void setOwnerId(String ownerId) { this.ownerId = ownerId; }
    public String getOwnerName() { return ownerName; }
    public void setOwnerName(String ownerName) { this.ownerName = ownerName; }
    public String getRecipientName() { return recipientName; }
    public void setRecipientName(String recipientName) { this.recipientName = recipientName; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
    public boolean isQueued() { return "QUEUED".equals(status); }
    public String getStatusText() {
        if ("QUEUED".equals(status)) return "Queued";
        if ("FAILED".equals(status)) return "Failed";
        return "Shared";
    }
    public String getFolderKey() { return folderKey; }
    public void setFolderKey(String folderKey) { this.folderKey = folderKey; }
}
package com.example.my_drive.model;

import java.time.LocalDateTime;

/** One row of the shares table, as shown in the history pages. */
public class ShareItem {

    private String shareId;         // opaque id for links and checkboxes (see ShareDAO.ShareKey)
    private boolean folder;
    private String fileName;        // file or folder name, for display
    private String sourcePath;      // full path it was shared from
    private long fileSize;
    private String username;        // the other person: recipient or sender
    private LocalDateTime sharedAt; // the upload timestamp: shares have no timestamp of their own
    private String sizeText;
    private String sharedText;
    private String status;          // QUEUED or SHARED
    private String ownerName;       // the sender
    private String recipientName;

    public String getShareId() { return shareId; }
    public void setShareId(String shareId) { this.shareId = shareId; }
    public boolean isFolder() { return folder; }
    public void setFolder(boolean folder) { this.folder = folder; }
    public String getFileName() { return fileName; }
    public void setFileName(String fileName) { this.fileName = fileName; }
    public String getSourcePath() { return sourcePath; }
    public void setSourcePath(String sourcePath) { this.sourcePath = sourcePath; }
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
    public String getOwnerName() { return ownerName; }
    public void setOwnerName(String ownerName) { this.ownerName = ownerName; }
    public String getRecipientName() { return recipientName; }
    public void setRecipientName(String recipientName) { this.recipientName = recipientName; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
    public boolean isQueued() { return "QUEUED".equals(status); }
    public String getStatusText() { return isQueued() ? "Queued" : "Shared"; }
}
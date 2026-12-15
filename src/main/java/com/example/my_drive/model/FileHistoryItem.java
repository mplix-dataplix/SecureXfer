package com.example.my_drive.model;

import java.time.LocalDateTime;
import java.util.Locale;

/** One row of Upload history: a file or an uploaded folder, UPLOADED or DELETED. */
public class FileHistoryItem {

    private String uploadId;        // Stamp.text of the upload timestamp: row id, and the download id
    private String fileName;        // the name the person gave the file
    private String sizeText;
    private String uploadedBy;
    private String ipAddress;
    private LocalDateTime uploadTime;
    private String uploadedText;
    private String status;          // UPLOADED or DELETED (a folder is DELETED when none of its files is left)
    private boolean folder;         // an uploaded folder, shown as one row

    public String getUploadId() { return uploadId; }
    public void setUploadId(String uploadId) { this.uploadId = uploadId; }
    public String getFileName() { return fileName; }
    public void setFileName(String fileName) { this.fileName = fileName; }
    public String getSizeText() { return sizeText; }
    public void setSizeText(String sizeText) { this.sizeText = sizeText; }
    public String getUploadedBy() { return uploadedBy; }
    public void setUploadedBy(String uploadedBy) { this.uploadedBy = uploadedBy; }
    public String getIpAddress() { return ipAddress; }
    public void setIpAddress(String ipAddress) { this.ipAddress = ipAddress; }
    public LocalDateTime getUploadTime() { return uploadTime; }
    public void setUploadTime(LocalDateTime uploadTime) { this.uploadTime = uploadTime; }
    public String getUploadedText() { return uploadedText; }
    public void setUploadedText(String uploadedText) { this.uploadedText = uploadedText; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }

    public boolean isFolder() { return folder; }
    public void setFolder(boolean folder) { this.folder = folder; }

    public boolean isDeleted() { return "DELETED".equals(status); }


    public boolean isOverwritten() { return "OVERWRITTEN".equals(status); }
    public String getStatusText() { return isDeleted() ? "Deleted" : isOverwritten() ? "Overwritten" : "Uploaded"; }
    /** Lower-case extension, for the file icon colour. */
    public String getExt() {
        if (folder) return "";
        int dot = fileName == null ? -1 : fileName.lastIndexOf('.');
        return dot < 0 ? "" : fileName.substring(dot + 1).toLowerCase(Locale.ROOT);
    }
}
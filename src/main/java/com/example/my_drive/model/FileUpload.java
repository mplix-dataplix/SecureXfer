package com.example.my_drive.model;

import java.time.LocalDateTime;

/**
 * One row of the files table: a file, or an uploaded folder. A folder row has the same columns; its filename is
 * the folder's full path ending in "/", and its size is the total of the files uploaded into it.
 */
public class FileUpload {

    private LocalDateTime uploadTimestamp;   // unique linking key, DATETIME(6)
    private String filename;                 // full path of the file on the server
    private String ipAddress;
    private String uploadedBy;               // username
    private long fileSize;
    private String status;                   // UPLOADED or DELETED
    private LocalDateTime uploadTime;

    public boolean isFolderRow() { return filename != null && filename.endsWith("/"); }

    public LocalDateTime getUploadTimestamp() { return uploadTimestamp; }
    public void setUploadTimestamp(LocalDateTime uploadTimestamp) { this.uploadTimestamp = uploadTimestamp; }
    public String getFilename() { return filename; }
    public void setFilename(String filename) { this.filename = filename; }
    public String getIpAddress() { return ipAddress; }
    public void setIpAddress(String ipAddress) { this.ipAddress = ipAddress; }
    public String getUploadedBy() { return uploadedBy; }
    public void setUploadedBy(String uploadedBy) { this.uploadedBy = uploadedBy; }
    public long getFileSize() { return fileSize; }
    public void setFileSize(long fileSize) { this.fileSize = fileSize; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
    public LocalDateTime getUploadTime() { return uploadTime; }
    public void setUploadTime(LocalDateTime uploadTime) { this.uploadTime = uploadTime; }
}
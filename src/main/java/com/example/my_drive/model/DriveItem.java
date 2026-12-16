package com.example.my_drive.model;

import java.time.LocalDateTime;

public class DriveItem {

    private boolean folder;
    private String name;
    private String path;        // folders: key used to open, download and delete
    private String sizeText;
    private Long sizeBytes;     // exact size for sorting; null for in / out / auto
    private String typeText;
    private LocalDateTime uploadTime;
    private String uploadedText;
    private String ipAddress;
    private String uploadId;    // single files: the file's upload timestamp as text (Stamp.text)
    private int fileCount;
    private boolean system;     // built-in folder such as "out": no share / delete / download-zip actions
    private String latestName;   // recent cards only: name of the newest file inside a folder

    public String getLatestName() { return latestName; }
    public void setLatestName(String latestName) { this.latestName = latestName; }
    public boolean isSystem() { return system; }
    public void setSystem(boolean system) { this.system = system; }
    public boolean isFolder() { return folder; }
    public void setFolder(boolean folder) { this.folder = folder; }
    public String getName() { return name; }
    public void setName(String name) { this.name = name; }
    public String getPath() { return path; }
    public void setPath(String path) { this.path = path; }
    public String getSizeText() { return sizeText; }
    public void setSizeText(String sizeText) { this.sizeText = sizeText; }
    public Long getSizeBytes() { return sizeBytes; }
    public void setSizeBytes(Long sizeBytes) { this.sizeBytes = sizeBytes; }
    public String getTypeText() { return typeText; }
    public void setTypeText(String typeText) { this.typeText = typeText; }
    public LocalDateTime getUploadTime() { return uploadTime; }
    public void setUploadTime(LocalDateTime uploadTime) { this.uploadTime = uploadTime; }
    public String getUploadedText() { return uploadedText; }
    public void setUploadedText(String uploadedText) { this.uploadedText = uploadedText; }
    public String getIpAddress() { return ipAddress; }
    public void setIpAddress(String ipAddress) { this.ipAddress = ipAddress; }
    public String getUploadId() { return uploadId; }
    public void setUploadId(String uploadId) { this.uploadId = uploadId; }
    public int getFileCount() { return fileCount; }
    public void setFileCount(int fileCount) { this.fileCount = fileCount; }
}
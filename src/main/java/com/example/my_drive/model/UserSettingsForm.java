package com.example.my_drive.model;

import java.util.ArrayList;
import java.util.List;

/** What the admin's edit page shows and submits. */
public class UserSettingsForm {

    public static final List<String> PROTOCOLS = List.of("HTTP", "SFTP", "FTP");

    private static final long KB = 1024L, MB = KB * 1024, GB = MB * 1024;

    private String username = "";
    private List<String> roles = new ArrayList<>();
    private List<String> protocols = new ArrayList<>();
    private String allowedExtensions = "";
    private String blockedExtensions = "";
    private String minValue = "";
    private String minUnit = "KB";
    private String maxValue = "";
    private String maxUnit = "GB";

    /** Fills the form from what is saved. */
    public static UserSettingsForm of(User user, List<String> protocols) {
        UserSettingsForm f = new UserSettingsForm();
        f.username = user.getUsername();
        f.roles = new ArrayList<>(user.getRoles());
        f.protocols = new ArrayList<>(protocols);
        f.allowedExtensions = user.getAllowedExtensions().replace(",", ", ");
        f.blockedExtensions = user.getBlockedExtensions().replace(",", ", ");
        String[] min = split(user.getMinSize());
        String[] max = split(user.getMaxSize());
        f.minValue = min[0]; f.minUnit = min[1];
        f.maxValue = max[0]; f.maxUnit = max[1];
        return f;
    }

    /** Biggest unit that divides the size exactly, so saving without changes never alters it. */
    private static String[] split(long bytes) {
        if (bytes > 0) {
            if (bytes % GB == 0) return new String[]{String.valueOf(bytes / GB), "GB"};
            if (bytes % MB == 0) return new String[]{String.valueOf(bytes / MB), "MB"};
            if (bytes % KB == 0) return new String[]{String.valueOf(bytes / KB), "KB"};
        }
        return new String[]{String.valueOf(bytes), "B"};
    }

    public String getUsername() { return username; }
    public void setUsername(String username) { this.username = username; }
    public List<String> getRoles() { return roles; }
    public void setRoles(List<String> roles) { this.roles = roles; }
    public List<String> getProtocols() { return protocols; }
    public void setProtocols(List<String> protocols) { this.protocols = protocols; }
    public String getAllowedExtensions() { return allowedExtensions; }
    public void setAllowedExtensions(String v) { this.allowedExtensions = v; }
    public String getBlockedExtensions() { return blockedExtensions; }
    public void setBlockedExtensions(String v) { this.blockedExtensions = v; }
    public String getMinValue() { return minValue; }
    public void setMinValue(String v) { this.minValue = v; }
    public String getMinUnit() { return minUnit; }
    public void setMinUnit(String v) { this.minUnit = v; }
    public String getMaxValue() { return maxValue; }
    public void setMaxValue(String v) { this.maxValue = v; }
    public String getMaxUnit() { return maxUnit; }
    public void setMaxUnit(String v) { this.maxUnit = v; }
}
package com.example.my_drive.model;

import java.util.ArrayList;
import java.util.List;

public class DriveView {

    private final List<DriveItem> items;
    private final String path;   

    public DriveView(List<DriveItem> items, String path) {
        this.items = items;
        this.path = path == null ? "" : path;
    }

    public List<DriveItem> getItems() { return items; }
    public String getPath() { return path; }

    public List<String> getTrail() {
        List<String> trail = new ArrayList<>();
        trail.add("");
        if (!path.isEmpty()) {
            int slash = path.indexOf('/');
            while (slash >= 0) {
                trail.add(path.substring(0, slash));
                slash = path.indexOf('/', slash + 1);
            }
            trail.add(path);
        }
        return trail;
    }

    public String getLocationName() {
        return path.isEmpty() ? "My files" : path.substring(path.lastIndexOf('/') + 1);
    }
}
package com.example.my_drive.model;

import java.util.List;

public class DriveView {

    private final List<DriveItem> items;
    private final List<Crumb> crumbs;

    public DriveView(List<DriveItem> items, List<Crumb> crumbs) {
        this.items = items;
        this.crumbs = crumbs;
    }

    public List<DriveItem> getItems() { return items; }
    public List<Crumb> getCrumbs() { return crumbs; }

    public String getLocationName() { return crumbs.get(crumbs.size() - 1).getName(); }
}
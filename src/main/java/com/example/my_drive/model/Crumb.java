package com.example.my_drive.model;

public class Crumb {

    private final String name;
    private final String path;

    public Crumb(String name, String path) {
        this.name = name;
        this.path = path;
    }

    public String getName() { return name; }
    public String getPath() { return path; }
}
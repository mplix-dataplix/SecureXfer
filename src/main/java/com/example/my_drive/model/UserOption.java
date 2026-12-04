package com.example.my_drive.model;

public class UserOption {

    private final String id;
    private final String username;

    public UserOption(String id, String username) {
        this.id = id;
        this.username = username;
    }

    public String getId() { return id; }
    public String getUsername() { return username; }
}
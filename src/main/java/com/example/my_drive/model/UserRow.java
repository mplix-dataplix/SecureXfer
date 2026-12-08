package com.example.my_drive.model;

import java.time.LocalDateTime;

/** One line of the admin "Display users" table. */
public class UserRow {

    private final String id;
    private final String username;
    private final String role;
    private final boolean locked;
    private final LocalDateTime createdAt;
    private String createdText;
    private boolean self;           // the signed-in admin: no actions are offered on their own row

    public UserRow(String id, String username, String role, boolean locked, LocalDateTime createdAt) {
        this.id = id;
        this.username = username;
        this.role = role;
        this.locked = locked;
        this.createdAt = createdAt;
    }

    public String getId() { return id; }
    public String getUsername() { return username; }
    public String getRole() { return role; }
    public boolean isLocked() { return locked; }
    public LocalDateTime getCreatedAt() { return createdAt; }
    public String getCreatedText() { return createdText; }
    public void setCreatedText(String createdText) { this.createdText = createdText; }
    public boolean isSelf() { return self; }
    public void setSelf(boolean self) { this.self = self; }
}

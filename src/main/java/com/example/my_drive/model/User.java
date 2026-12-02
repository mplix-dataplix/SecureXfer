package com.example.my_drive.model;

public class User {

    private String userId;
    private String username;
    private String email;
    private String password; // BCrypt hash

    public User() {
    }

    public User(String userId,String username,String email,String password) {
        this.userId=userId;
        this.username=username;
        this.email=email;
        this.password=password;
    }

    public String getUserId() {
        return userId;
    }

    public String getUsername() {
        return username;
    }


    public String getPassword() {
        return password;
    }
    public String getEmail() {
        return email;
    }

    public void setEmail(String email) {
        this.email = email;
    }

      public void setUserId(String userId) {
        this.userId=userId;
    }


    public void setUsername(String username) {
        this.username=username;
    }

    public void setPassword(String password) {
        this.password=password;
    }
}
package com.example.my_drive.model;

public class User {

    private final String userId;
    private final String username;
    private final String email;
    private final String password; // BCrypt hash
    private final Role role;



    public User(String userId,String username,String email,String password, Role role) {
        this.userId=userId;
        this.username=username;
        this.email=email;
        this.password=password;
        this.role=role;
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

    public Role getRole() { 
        return role;
    }
   
}
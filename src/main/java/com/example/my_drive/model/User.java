package com.example.my_drive.model;

public class User {

    private final String userId;
    private final String username;
    private final String password; // BCrypt hash
    private final Role role;
    private final boolean locked;   // a locked account cannot sign in



    public User(String userId,String username,String password, Role role) {
        this(userId,username,password,role,false);
    }

    public User(String userId,String username,String password, Role role, boolean locked) {
        this.userId=userId;
        this.username=username;
        this.password=password;
        this.role=role;
        this.locked=locked;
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
    public Role getRole() { 
        return role;
    }
    public boolean isLocked() {
        return locked;
    }
   
}
package com.example.my_drive.model;

public enum Role {
    ADMIN,USER;

    public static Role fromString(String value) {
        for(Role r:values()) {
            if(r.name().equals(value)) {
                return r;
            }
        }
        return null;
    }
}
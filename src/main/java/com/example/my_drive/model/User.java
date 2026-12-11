package com.example.my_drive.model;

public class User {

    /** New accounts start with a minimum size of 1 KB and a maximum of 1 GB. */
    public static final long DEFAULT_MIN_SIZE = 1024L;
    public static final long DEFAULT_MAX_SIZE = 1024L * 1024 * 1024;

    private final String userId;
    private final String username;
    private final String password; // BCrypt hash
    private final Role role;
    private final boolean enabled;  // a disabled account cannot sign in
    private final String inPath;    // full path of the account's in folder
    private final String outPath;   // full path of the account's out folder
    private final long minSize;     // bytes
    private final long maxSize;     // bytes
    private final String allowedExtensions;   // comma separated, empty = no restriction
    private final String blockedExtensions;   // comma separated, empty = nothing blocked

    public User(String userId, String username, String password, Role role) {
        this(userId, username, password, role, true);
    }

    public User(String userId, String username, String password, Role role, boolean enabled) {
        this(userId, username, password, role, enabled, "", "",
                DEFAULT_MIN_SIZE, DEFAULT_MAX_SIZE, "", "");
    }

    /** A new account: enabled, default size limits, no extension rules. */
    public User(String userId, String username, String password, Role role, String inPath, String outPath) {
        this(userId, username, password, role, true, inPath, outPath,
                DEFAULT_MIN_SIZE, DEFAULT_MAX_SIZE, "", "");
    }

    public User(String userId, String username, String password, Role role, boolean enabled,
                String inPath, String outPath, long minSize, long maxSize,
                String allowedExtensions, String blockedExtensions) {
        this.userId = userId;
        this.username = username;
        this.password = password;
        this.role = role;
        this.enabled = enabled;
        this.inPath = inPath == null ? "" : inPath;
        this.outPath = outPath == null ? "" : outPath;
        this.minSize = minSize;
        this.maxSize = maxSize;
        this.allowedExtensions = allowedExtensions == null ? "" : allowedExtensions;
        this.blockedExtensions = blockedExtensions == null ? "" : blockedExtensions;
    }

    public String getUserId() { return userId; }
    public String getUsername() { return username; }
    public String getPassword() { return password; }
    public Role getRole() { return role; }
    public boolean isEnabled() { return enabled; }
    public String getInPath() { return inPath; }
    public String getOutPath() { return outPath; }
    public long getMinSize() { return minSize; }
    public long getMaxSize() { return maxSize; }
    public String getAllowedExtensions() { return allowedExtensions; }
    public String getBlockedExtensions() { return blockedExtensions; }
}
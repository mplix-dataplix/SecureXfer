-- Run ONCE, as a MariaDB admin (e.g. root):   mariadb -u root -p < db/setup-mariadb.sql
-- Change the password below, and use the same values in your .env file.

CREATE DATABASE IF NOT EXISTS my_drive CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;

CREATE USER IF NOT EXISTS 'my_drive_user'@'localhost' IDENTIFIED BY 'Default_password';
GRANT SELECT, INSERT, UPDATE, DELETE ON my_drive.* TO 'my_drive_user'@'localhost';
FLUSH PRIVILEGES;

USE my_drive;

CREATE TABLE IF NOT EXISTS users (
    user_id       BIGINT       NOT NULL AUTO_INCREMENT PRIMARY KEY,   -- 1, 2, 3 ... made by the database
    username      VARCHAR(30)  NOT NULL UNIQUE,
    password_hash VARCHAR(100) NOT NULL,
    enabled       BOOLEAN      NOT NULL DEFAULT TRUE,                 -- FALSE = disabled, cannot sign in
    in_path       VARCHAR(1024) NOT NULL DEFAULT '',                  -- full path of the in folder
    out_path      VARCHAR(1024) NOT NULL DEFAULT '',                  -- full path of the out folder
    min_size      BIGINT        NOT NULL DEFAULT 1024,                -- 1 KB
    max_size      BIGINT        NOT NULL DEFAULT 1073741824,          -- 1 GB
    allowed_extensions VARCHAR(1000) NOT NULL DEFAULT '',
    blocked_extensions VARCHAR(1000) NOT NULL DEFAULT '',
    created_at    TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE IF NOT EXISTS roles (
    role_id TINYINT     NOT NULL AUTO_INCREMENT PRIMARY KEY,          
    name    VARCHAR(20) NOT NULL UNIQUE                               
);

-- Safe to run again: existing names are skipped.
INSERT IGNORE INTO roles (name) VALUES ('USER'), ('ADMIN'), ('SUPER_ADMIN');

CREATE TABLE IF NOT EXISTS user_roles (
    user_id BIGINT  NOT NULL,
    role_id TINYINT NOT NULL,                                         -- same type as roles.role_id
    PRIMARY KEY (user_id, role_id),
    CONSTRAINT fk_user_roles_user FOREIGN KEY (user_id) REFERENCES users (user_id) ON DELETE CASCADE,
    CONSTRAINT fk_user_roles_role FOREIGN KEY (role_id) REFERENCES roles (role_id)
);

CREATE TABLE IF NOT EXISTS role_permissions (
    role_id    TINYINT     NOT NULL,                                  -- same type as roles.role_id
    permission VARCHAR(50) NOT NULL,
    PRIMARY KEY (role_id, permission),
    CONSTRAINT fk_role_permissions_role FOREIGN KEY (role_id) REFERENCES roles (role_id) ON DELETE CASCADE
);


INSERT IGNORE INTO role_permissions (role_id, permission)
SELECT r.role_id, p.permission
FROM roles r
JOIN (SELECT 'VIEW_ADMIN_DASHBOARD' AS permission     
      UNION ALL SELECT 'USE_AUTO_FOLDER'              
      UNION ALL SELECT 'VIEW_UPLOAD_HISTORY'         
      UNION ALL SELECT 'VIEW_SHARE_REPORTS'          
      UNION ALL SELECT 'MANAGE_USERS'             
      UNION ALL SELECT 'RESET_PASSWORDS') p          
WHERE r.name IN ('ADMIN', 'SUPER_ADMIN');

INSERT IGNORE INTO role_permissions (role_id, permission)
SELECT role_id, 'MANAGE_ROLES' FROM roles WHERE name = 'SUPER_ADMIN';


CREATE TABLE IF NOT EXISTS user_protocols (
    user_id  BIGINT      NOT NULL,
    protocol VARCHAR(20) NOT NULL,
    PRIMARY KEY (user_id, protocol),
    CONSTRAINT fk_protocols_user FOREIGN KEY (user_id) REFERENCES users (user_id) ON DELETE CASCADE
);


CREATE TABLE IF NOT EXISTS files (
    upload_timestamp DATETIME(6)   NOT NULL,                  -- unique linking key
    filename         VARCHAR(700)  NOT NULL,                  -- full path of the file on the server
    ip_address       VARCHAR(45)   NULL,
    uploaded_by      VARCHAR(30)   NOT NULL,                  -- username
    file_size        BIGINT        NOT NULL,
    status           VARCHAR(12)   NOT NULL DEFAULT 'UPLOADED',
    upload_time      DATETIME      NOT NULL,
    PRIMARY KEY (upload_timestamp),
    CONSTRAINT chk_files_status CHECK (status IN ('UPLOADED', 'DELETED', 'OVERWRITTEN')),   -- DELETED / OVERWRITTEN = gone from disk, row kept for Upload history
    CONSTRAINT fk_files_user FOREIGN KEY (uploaded_by) REFERENCES users (username)
        ON UPDATE CASCADE ON DELETE CASCADE,
    INDEX idx_files_user (uploaded_by, status, upload_timestamp),
    INDEX idx_files_upload_time (upload_time)
);


CREATE TABLE IF NOT EXISTS shares (
    upload_timestamp DATETIME(6)   NOT NULL,
    filename         VARCHAR(700)  NOT NULL,                  -- full path it was shared from
    sender           VARCHAR(30)   NOT NULL,                  -- username
    recipient        VARCHAR(30)   NOT NULL,                  -- username
    status           VARCHAR(10)   NOT NULL DEFAULT 'QUEUED',
    PRIMARY KEY (recipient, filename),
    CONSTRAINT chk_shares_status CHECK (status IN ('QUEUED', 'SHARED')),
    CONSTRAINT fk_shares_upload    FOREIGN KEY (upload_timestamp) REFERENCES files (upload_timestamp)
        ON DELETE CASCADE,
    CONSTRAINT fk_shares_sender    FOREIGN KEY (sender)    REFERENCES users (username)
        ON UPDATE CASCADE ON DELETE CASCADE,
    CONSTRAINT fk_shares_recipient FOREIGN KEY (recipient) REFERENCES users (username)
        ON UPDATE CASCADE ON DELETE CASCADE,
    INDEX idx_shares_upload (upload_timestamp),
    INDEX idx_shares_sender (sender, upload_timestamp)
);

-- Dashboard permissions (ADMIN and SUPER_ADMIN)
INSERT IGNORE INTO role_permissions (role_id, permission)
SELECT r.role_id, p.permission
FROM roles r
JOIN (SELECT 'VIEW_DASHBOARD_WIDGETS' AS permission
      UNION ALL SELECT 'EDIT_DASHBOARD') p
WHERE r.name IN ('ADMIN', 'SUPER_ADMIN');

-- Network and Date and time (SUPER_ADMIN only)
INSERT IGNORE INTO role_permissions (role_id, permission)
SELECT r.role_id, p.permission
FROM roles r
JOIN (SELECT 'MANAGE_NETWORK' AS permission
      UNION ALL SELECT 'MANAGE_TIME') p
WHERE r.name = 'SUPER_ADMIN';


-- Saved dashboard layouts; user_id 0 is the layout for everyone, so there is no foreign key.
CREATE TABLE IF NOT EXISTS dashboard_layout (
    user_id  BIGINT      NOT NULL,
    widget   VARCHAR(30) NOT NULL,
    position INT         NOT NULL,
    width    TINYINT     NOT NULL,
    visible  BOOLEAN     NOT NULL DEFAULT TRUE,
    height   TINYINT     NOT NULL DEFAULT 0,
    PRIMARY KEY (user_id, widget)
);

-- Syslog (SUPER_ADMIN only)
INSERT IGNORE INTO role_permissions (role_id, permission)
SELECT role_id, 'MANAGE_SYSLOG' FROM roles WHERE name = 'SUPER_ADMIN';
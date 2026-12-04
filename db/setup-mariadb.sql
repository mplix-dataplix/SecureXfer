-- Run ONCE, as a MariaDB admin (e.g. root):   mariadb -u root -p < db/setup-mariadb.sql
-- Change the password below, and use the same values in your .env file.

CREATE DATABASE IF NOT EXISTS my_drive CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;

CREATE USER IF NOT EXISTS 'my_drive_user'@'localhost' IDENTIFIED BY 'Default_password';
GRANT SELECT, INSERT, UPDATE, DELETE ON my_drive.* TO 'my_drive_user'@'localhost';
FLUSH PRIVILEGES;

USE my_drive;

CREATE TABLE IF NOT EXISTS users (
    user_id       VARCHAR(36)  NOT NULL PRIMARY KEY,
    username      VARCHAR(30)  NOT NULL UNIQUE,
    password_hash VARCHAR(100) NOT NULL,
    role          VARCHAR(10)  NOT NULL DEFAULT 'USER',
    created_at    TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT chk_users_role CHECK (role IN ('ADMIN', 'USER'))
);

USE my_drive;
CREATE TABLE IF NOT EXISTS files (
    upload_id        BIGINT        NOT NULL AUTO_INCREMENT PRIMARY KEY,
    user_id          VARCHAR(36)   NOT NULL,
    folder_id        VARCHAR(36)   NULL,
    file_name        VARCHAR(255)  NOT NULL,
    stored_file_name VARCHAR(255)  NOT NULL,
    file_path        VARCHAR(1024) NOT NULL,
    relative_path    VARCHAR(1000) NOT NULL DEFAULT '',
    file_size        BIGINT        NOT NULL,
    file_type        VARCHAR(255)  NULL,
    ip_address       VARCHAR(45)   NULL,
    upload_time      TIMESTAMP     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT fk_files_user FOREIGN KEY (user_id) REFERENCES users (user_id) ON DELETE CASCADE,
    INDEX idx_files_user (user_id, upload_time),
    INDEX idx_files_folder (user_id, folder_id)
);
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
    locked        BOOLEAN      NOT NULL DEFAULT FALSE, 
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

USE my_drive;
CREATE TABLE IF NOT EXISTS shares (
    share_id     BIGINT      NOT NULL AUTO_INCREMENT PRIMARY KEY,
    upload_id    BIGINT      NOT NULL,
    owner_id     VARCHAR(36) NOT NULL,
    recipient_id VARCHAR(36) NOT NULL,
    shared_at    TIMESTAMP   NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT fk_shares_file      FOREIGN KEY (upload_id)    REFERENCES files (upload_id) ON DELETE CASCADE,
    CONSTRAINT fk_shares_owner     FOREIGN KEY (owner_id)     REFERENCES users (user_id)   ON DELETE CASCADE,
    CONSTRAINT fk_shares_recipient FOREIGN KEY (recipient_id) REFERENCES users (user_id)   ON DELETE CASCADE,
    CONSTRAINT uq_shares_file_recipient UNIQUE (upload_id, recipient_id),
    INDEX idx_shares_recipient (recipient_id, shared_at),
    INDEX idx_shares_owner (owner_id, shared_at)
);

USE my_drive;
CREATE TABLE IF NOT EXISTS shares (
    share_id     BIGINT       NOT NULL AUTO_INCREMENT PRIMARY KEY,
    owner_id     VARCHAR(36)  NOT NULL,
    recipient_id VARCHAR(36)  NOT NULL,
    kind         VARCHAR(6)   NOT NULL,
    upload_id    BIGINT       NULL,
    folder_key   VARCHAR(540) NULL,
    item_name    VARCHAR(255) NOT NULL,
    status       VARCHAR(10)  NOT NULL DEFAULT 'QUEUED',   -- QUEUED while being shared, then SHARED (or FAILED)
    shared_at    TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT chk_shares_kind CHECK (kind IN ('FILE', 'FOLDER')),
    CONSTRAINT chk_shares_status CHECK (status IN ('QUEUED', 'SHARED', 'FAILED')),
    CONSTRAINT fk_shares_owner     FOREIGN KEY (owner_id)     REFERENCES users (user_id)   ON DELETE CASCADE,
    CONSTRAINT fk_shares_recipient FOREIGN KEY (recipient_id) REFERENCES users (user_id)   ON DELETE CASCADE,
    CONSTRAINT fk_shares_file      FOREIGN KEY (upload_id)    REFERENCES files (upload_id) ON DELETE CASCADE,
    CONSTRAINT uq_shares_file   UNIQUE (upload_id, recipient_id),
    CONSTRAINT uq_shares_folder UNIQUE (owner_id, recipient_id, folder_key),
    INDEX idx_shares_recipient (recipient_id, shared_at),
    INDEX idx_shares_owner (owner_id, shared_at)
);
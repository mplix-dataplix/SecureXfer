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
    email         VARCHAR(254) NOT NULL UNIQUE,
    password_hash VARCHAR(100) NOT NULL,
    role          VARCHAR(10)  NOT NULL DEFAULT 'USER',
    created_at    TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT chk_users_role CHECK (role IN ('ADMIN', 'USER'))
);
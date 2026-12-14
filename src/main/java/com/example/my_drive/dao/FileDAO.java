package com.example.my_drive.dao;

import com.example.my_drive.model.FileUpload;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.util.List;

/** The files table. People are identified by username; files by their upload timestamp. */
@Repository
public class FileDAO {

    private static final String COLUMNS =
            "upload_timestamp, filename, ip_address, uploaded_by, file_size, status, upload_time";

    private static final RowMapper<FileUpload> MAPPER = (rs, rowNum) -> {
        FileUpload f = new FileUpload();
        f.setUploadTimestamp(rs.getTimestamp("upload_timestamp").toLocalDateTime());
        f.setFilename(rs.getString("filename"));
        f.setIpAddress(rs.getString("ip_address"));
        f.setUploadedBy(rs.getString("uploaded_by"));
        f.setFileSize(rs.getLong("file_size"));
        f.setStatus(rs.getString("status"));
        Timestamp time = rs.getTimestamp("upload_time");
        f.setUploadTime(time == null ? null : time.toLocalDateTime());
        return f;
    };

    private final JdbcTemplate jdbcTemplate;

    public FileDAO(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    public int save(FileUpload f) {
        return jdbcTemplate.update(
                "insert into files (" + COLUMNS + ") values (?, ?, ?, ?, ?, ?, ?)",
                Timestamp.valueOf(f.getUploadTimestamp()), f.getFilename(), f.getIpAddress(), f.getUploadedBy(),
                f.getFileSize(), f.getStatus(), Timestamp.valueOf(f.getUploadTime()));
    }

    /** Everything one person has, newest first. */
    public List<FileUpload> findByUploadedBy(String username) {
        return jdbcTemplate.query(
                "select " + COLUMNS + " from files where uploaded_by = ? order by upload_timestamp desc",
                MAPPER, username);
    }

    public FileUpload findByUploadedByAndTimestamp(String username, LocalDateTime stamp) {
        List<FileUpload> files = jdbcTemplate.query(
                "select " + COLUMNS + " from files where uploaded_by = ? and upload_timestamp = ?",
                MAPPER, username, Timestamp.valueOf(stamp));
        return files.isEmpty() ? null : files.get(0);
    }

    /** Files of one person that are smaller than the given size (in bytes). */
    public List<FileUpload> findSmallerThan(String username, long minSize) {
        return jdbcTemplate.query(
                "select " + COLUMNS + " from files where uploaded_by = ? and file_size < ? order by upload_timestamp",
                MAPPER, username, minSize);
    }

    public int deleteByUploadedByAndTimestamp(String username, LocalDateTime stamp) {
        return jdbcTemplate.update("delete from files where uploaded_by = ? and upload_timestamp = ?",
                username, Timestamp.valueOf(stamp));
    }

    public int deleteByUploadedByAndFilename(String username, String filename) {
        return jdbcTemplate.update("delete from files where uploaded_by = ? and filename = ?", username, filename);
    }

    /** After an account folder is renamed: swaps the start of every saved path (prefixes end with "/"). */
    public int rewritePathPrefix(String oldPrefix, String newPrefix) {
        int len = oldPrefix.codePointCount(0, oldPrefix.length());
        return jdbcTemplate.update(
                "update files set filename = concat(?, substring(filename, ?)) "
                        + "where binary left(filename, ?) = binary ?",
                newPrefix, len + 1, len, oldPrefix);
    }

    /** How many files a person has; with a status, only those with that status. */
    public long count(String username, String status) {
        Long n = status == null
                ? jdbcTemplate.queryForObject("select count(*) from files where uploaded_by = ?", Long.class, username)
                : jdbcTemplate.queryForObject("select count(*) from files where uploaded_by = ? and status = ?",
                        Long.class, username, status);
        return n == null ? 0 : n;
    }
}
package com.example.my_drive.dao;

import com.example.my_drive.model.FileUpload;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.util.List;

@Repository
public class FileDAO {

    private static final RowMapper<FileUpload> MAPPER = (rs, rowNum) -> {
        FileUpload f = new FileUpload();
        f.setUploadId(rs.getLong("upload_id"));
        f.setUserId(rs.getString("user_id"));
        f.setFolderId(rs.getString("folder_id"));
        f.setFileName(rs.getString("file_name"));
        f.setStoredFileName(rs.getString("stored_file_name"));
        f.setFilePath(rs.getString("file_path"));
        f.setRelativePath(rs.getString("relative_path"));
        f.setFileSize(rs.getLong("file_size"));
        f.setFileType(rs.getString("file_type"));
        f.setIpAddress(rs.getString("ip_address"));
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
                "insert into files (user_id, folder_id, file_name, stored_file_name, file_path, "
                        + "relative_path, file_size, file_type, ip_address) values (?, ?, ?, ?, ?, ?, ?, ?, ?)",
                f.getUserId(), f.getFolderId(), f.getFileName(), f.getStoredFileName(), f.getFilePath(),
                f.getRelativePath(), f.getFileSize(), f.getFileType(), f.getIpAddress());
    }

    public List<FileUpload> findByUserId(String userId) {
        return jdbcTemplate.query(
                "select upload_id, user_id, folder_id, file_name, stored_file_name, file_path, relative_path, "
                        + "file_size, file_type, ip_address, upload_time from files "
                        + "where user_id = ? order by upload_time desc, upload_id desc",
                MAPPER, userId);
    }
        private static final String COLUMNS = "upload_id, user_id, folder_id, file_name, stored_file_name, "
            + "file_path, relative_path, file_size, file_type, ip_address, upload_time";

        public FileUpload findSharedFile(long shareId, String userId) {
        List<FileUpload> files = jdbcTemplate.query(
                "select " + COLUMNS + " from files where upload_id = "
                        + "(select upload_id from shares where share_id = ? "
                        + "and (owner_id = ? or (recipient_id = ? and status = 'SHARED')))",
                MAPPER, shareId, userId, userId);
        return files.isEmpty() ? null : files.get(0);
    }

        /** After a folder move or rename: swaps the start of every saved path. */
    public int rewritePathPrefix(String userId, String oldPrefix, String newPrefix) {
        int len = oldPrefix.codePointCount(0, oldPrefix.length());
        return jdbcTemplate.update(
                "update files set file_path = concat(?, substring(file_path, ?)) "
                        + "where user_id = ? and left(file_path, ?) = ?",
                newPrefix, len + 1, userId, len, oldPrefix);
    }

        public int deleteByUserIdAndFilePath(String userId, String filePath) {
        return jdbcTemplate.update("delete from files where user_id = ? and file_path = ?", userId, filePath);
    }
    
    public List<FileUpload> findByFolderIdAndUserId(String folderId, String userId) {
        return jdbcTemplate.query(
                "select " + COLUMNS + " from files where folder_id = ? and user_id = ? "
                        + "order by relative_path, file_name",
                MAPPER, folderId, userId);
    }

    public FileUpload findByUploadIdAndUserId(long uploadId, String userId) {
        List<FileUpload> files = jdbcTemplate.query(
                "select " + COLUMNS + " from files where upload_id = ? and user_id = ?",
                MAPPER, uploadId, userId);
        return files.isEmpty() ? null : files.get(0);
    }

    /** Files of one user that are smaller than the given size (in bytes). */
    public List<FileUpload> findSmallerThan(String userId, long minSize) {
        return jdbcTemplate.query(
                "select " + COLUMNS + " from files where user_id = ? and file_size < ? order by upload_id",
                MAPPER, userId, minSize);
    }

    public int deleteByUploadIdAndUserId(long uploadId, String userId) {
        return jdbcTemplate.update("delete from files where upload_id = ? and user_id = ?", uploadId, userId);
    }

    public long count(String userId, String status) {
        Long n = status == null
                ? jdbcTemplate.queryForObject("select count(*) from files where user_id = ?", Long.class, userId)
                : jdbcTemplate.queryForObject("select count(*) from files where user_id = ? and status = ?",
                        Long.class, userId, status);
        return n == null ? 0 : n;
    }
}
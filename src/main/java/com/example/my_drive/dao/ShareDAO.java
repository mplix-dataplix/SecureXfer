package com.example.my_drive.dao;

import com.example.my_drive.model.ShareItem;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.util.List;

@Repository
public class ShareDAO {

    private static final RowMapper<ShareItem> LIST_MAPPER = (rs, rowNum) -> {
        ShareItem s = new ShareItem();
        s.setShareId(rs.getLong("share_id"));
        s.setFolder("FOLDER".equals(rs.getString("kind")));
        s.setFileName(rs.getString("item_name"));
        s.setFileSize(rs.getLong("file_size"));          // NULL for folders reads as 0
        s.setUsername(rs.getString("username"));
        Timestamp time = rs.getTimestamp("shared_at");
        s.setSharedAt(time == null ? null : time.toLocalDateTime());
        return s;
    };

    private static final RowMapper<ShareItem> REF_MAPPER = (rs, rowNum) -> {
        ShareItem s = new ShareItem();
        s.setShareId(rs.getLong("share_id"));
        s.setFolder("FOLDER".equals(rs.getString("kind")));
        s.setFileName(rs.getString("item_name"));
        s.setOwnerId(rs.getString("owner_id"));
        s.setFolderKey(rs.getString("folder_key"));
        return s;
    };

    private final JdbcTemplate jdbcTemplate;

    public ShareDAO(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    public int createFile(String ownerId, String recipientId, long uploadId, String name) {
        return jdbcTemplate.update(
                "insert into shares (owner_id, recipient_id, kind, upload_id, item_name) values (?, ?, 'FILE', ?, ?)",
                ownerId, recipientId, uploadId, name);
    }

    public int createFolder(String ownerId, String recipientId, String folderKey, String name) {
        return jdbcTemplate.update(
                "insert into shares (owner_id, recipient_id, kind, folder_key, item_name) values (?, ?, 'FOLDER', ?, ?)",
                ownerId, recipientId, folderKey, name);
    }

    /** Things others sent to this user; "username" is the sender. */
    public List<ShareItem> findReceived(String userId) {
        return jdbcTemplate.query(
                "select s.share_id, s.kind, s.item_name, f.file_size, u.username, s.shared_at "
                        + "from shares s left join files f on f.upload_id = s.upload_id "
                        + "join users u on u.user_id = s.owner_id "
                        + "where s.recipient_id = ? order by s.shared_at desc, s.share_id desc",
                LIST_MAPPER, userId);
    }

    /** Things this user sent; "username" is the recipient. */
    public List<ShareItem> findSent(String userId) {
        return jdbcTemplate.query(
                "select s.share_id, s.kind, s.item_name, f.file_size, u.username, s.shared_at "
                        + "from shares s left join files f on f.upload_id = s.upload_id "
                        + "join users u on u.user_id = s.recipient_id "
                        + "where s.owner_id = ? order by s.shared_at desc, s.share_id desc",
                LIST_MAPPER, userId);
    }

    /** A share, but only if the user is its sender or its recipient. */
    public ShareItem findAccessible(long shareId, String userId) {
        List<ShareItem> found = jdbcTemplate.query(
                "select share_id, kind, item_name, owner_id, folder_key from shares "
                        + "where share_id = ? and (owner_id = ? or recipient_id = ?)",
                REF_MAPPER, shareId, userId, userId);
        return found.isEmpty() ? null : found.get(0);
    }

    public List<ShareItem> findFolderShares(String ownerId) {
        return jdbcTemplate.query(
                "select share_id, kind, item_name, owner_id, folder_key from shares "
                        + "where owner_id = ? and kind = 'FOLDER'",
                REF_MAPPER, ownerId);
    }

    public int deleteByIdAndOwner(long shareId, String ownerId) {
        return jdbcTemplate.update("delete from shares where share_id = ? and owner_id = ?", shareId, ownerId);
    }
}
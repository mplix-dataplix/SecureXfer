package com.example.my_drive.dao;

import com.example.my_drive.model.ShareItem;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;
import java.time.LocalDateTime;

import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;

import java.sql.PreparedStatement;
import java.sql.Statement;
import java.sql.Timestamp;
import java.util.Collections;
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
        s.setStatus(rs.getString("status"));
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


public record HistoryFilter(LocalDateTime from, LocalDateTime toExclusive, String person, Long withinSeconds, List<Long> ids,
                            String sort, String dir) { }

public int countReceived(String userId, HistoryFilter f) {
    return count("recipient_id", "owner_id", userId, f);
}

public int countSent(String userId, HistoryFilter f) {
    return count("owner_id", "recipient_id", userId, f);
}

public List<ShareItem> findReceivedPage(String userId, HistoryFilter f, int limit, int offset) {
    return findPage("recipient_id", "owner_id", userId, f, limit, offset);
}

public List<ShareItem> findSentPage(String userId, HistoryFilter f, int limit, int offset) {
    return findPage("owner_id", "recipient_id", userId, f, limit, offset);
}


public long countByStatus(String ownerId, String status) {
    Long n = jdbcTemplate.queryForObject(
            "select count(*) from shares where owner_id = ? and status = ?", Long.class, ownerId, status);
    return n == null ? 0 : n;
}

private int count(String me, String other, String userId, HistoryFilter f) {
    List<Object> args = new java.util.ArrayList<>();
    String sql = "select count(*) from shares s join users u on u.user_id = s." + other
            + where(me, userId, f, args);
    Integer n = jdbcTemplate.queryForObject(sql, Integer.class, args.toArray());
    return n == null ? 0 : n;
}

private List<ShareItem> findPage(String me, String other, String userId, HistoryFilter f, int limit, int offset) {
    List<Object> args = new java.util.ArrayList<>();
    String sql = "select s.share_id, s.kind, s.item_name, s.status, f.file_size, u.username, s.shared_at "
            + "from shares s left join files f on f.upload_id = s.upload_id "
            + "join users u on u.user_id = s." + other
            + where(me, userId, f, args)
            + orderBy(f, false) + " limit ? offset ?";
    args.add(limit);
    args.add(offset);
    return jdbcTemplate.query(sql, LIST_MAPPER, args.toArray());
}

private static String where(String me, String userId, HistoryFilter f, List<Object> args) {
    StringBuilder w = new StringBuilder(" where s." + me + " = ?");
    args.add(userId);
    addDateRange(w, f, args);
    addIds(w, f, args);
    if (f.person() != null && !f.person().isBlank()) {
        w.append(" and lower(u.username) like ? escape '!'");
        args.add(likePattern(f.person()));
    }
    if ("recipient_id".equals(me)) {
        w.append(" and s.status <> 'FAILED'");     // a sender's failed attempts stay private
    }
    return w.toString();
}

private static void addDateRange(StringBuilder w, HistoryFilter f, List<Object> args) {
    if (f.from() != null) {
        w.append(" and s.shared_at >= ?");
        args.add(Timestamp.valueOf(f.from()));
    }
    if (f.toExclusive() != null) {
        w.append(" and s.shared_at < ?");
        args.add(Timestamp.valueOf(f.toExclusive()));
    }
    if (f.withinSeconds() != null) {          // measured on the database clock, so time zones can't skew it
        w.append(" and s.shared_at >= date_sub(now(), interval ? second)");
        args.add(f.withinSeconds());
    }
}


private static String orderBy(HistoryFilter f, boolean report) {
    String dir = "asc".equals(f.dir()) ? "asc" : "desc";
    String col = switch (f.sort() == null ? "" : f.sort()) {
        case "date"      -> "s.shared_at";
        case "name"      -> "lower(s.item_name)";
        case "size"      -> "coalesce(f.file_size, 0)";      // folders count as 0
        case "status"    -> "s.status";                      // FAILED < QUEUED < SHARED, same as the labels
        case "person"    -> report ? null : "lower(u.username)";
        case "owner"     -> report ? "lower(ou.username)" : null;
        case "recipient" -> report ? "lower(ru.username)" : null;
        default          -> null;
    };
    if (col == null) return " order by s.shared_at desc, s.share_id desc";
    String tie = "s.shared_at".equals(col) ? "" : ", s.shared_at desc";
    return " order by " + col + " " + dir + tie + ", s.share_id " + dir;
}

private static void addIds(StringBuilder w, HistoryFilter f, List<Object> args) {
    if (f.ids() == null || f.ids().isEmpty()) return;
    w.append(" and s.share_id in (").append(String.join(",", Collections.nCopies(f.ids().size(), "?"))).append(")");
    args.addAll(f.ids());
}

/** "contains" pattern for LIKE ... ESCAPE '!', with the user's own % and _ made literal. */
private static String likePattern(String text) {
    String escaped = text.trim().toLowerCase().replace("!", "!!").replace("%", "!%").replace("_", "!_");
    return "%" + escaped + "%";
}

    /* ------------------------------------------------ admin report: every share */

    private static final RowMapper<ShareItem> REPORT_MAPPER = (rs, rowNum) -> {
        ShareItem s = new ShareItem();
        s.setShareId(rs.getLong("share_id"));
        s.setFolder("FOLDER".equals(rs.getString("kind")));
        s.setFileName(rs.getString("item_name"));
        s.setFileSize(rs.getLong("file_size"));          // NULL for folders reads as 0
        s.setStatus(rs.getString("status"));
        s.setOwnerName(rs.getString("owner_name"));
        s.setRecipientName(rs.getString("recipient_name"));
        Timestamp time = rs.getTimestamp("shared_at");
        s.setSharedAt(time == null ? null : time.toLocalDateTime());
        return s;
    };

    private static final String REPORT_FROM = " from shares s left join files f on f.upload_id = s.upload_id "
            + "join users ou on ou.user_id = s.owner_id join users ru on ru.user_id = s.recipient_id";

    public int countAll(HistoryFilter f) {
        List<Object> args = new java.util.ArrayList<>();
        Integer n = jdbcTemplate.queryForObject(
                "select count(*)" + REPORT_FROM + reportWhere(f, args), Integer.class, args.toArray());
        return n == null ? 0 : n;
    }

    /** Every share, newest first, whoever sent it. The person filter matches sender or recipient. */
    public List<ShareItem> findAllPage(HistoryFilter f, int limit, int offset) {
        List<Object> args = new java.util.ArrayList<>();
        String sql = "select s.share_id, s.kind, s.item_name, s.status, f.file_size, s.shared_at, "
                + "ou.username as owner_name, ru.username as recipient_name"
                + REPORT_FROM + reportWhere(f, args)
                + orderBy(f, true) + " limit ? offset ?";
        args.add(limit);
        args.add(offset);
        return jdbcTemplate.query(sql, REPORT_MAPPER, args.toArray());
    }

    private static String reportWhere(HistoryFilter f, List<Object> args) {
        StringBuilder w = new StringBuilder(" where 1 = 1");
        addDateRange(w, f, args);
        addIds(w, f, args);
        if (f.person() != null && !f.person().isBlank()) {
            w.append(" and (lower(ou.username) like ? escape '!' or lower(ru.username) like ? escape '!')");
            String pattern = likePattern(f.person());
            args.add(pattern);
            args.add(pattern);
        }
        return w.toString();
    }

    /** New shares start as QUEUED; ShareQueue marks them SHARED. Returns the new share id. */
    public long createFile(String ownerId, String recipientId, long uploadId, String name) {
        return insert("insert into shares (owner_id, recipient_id, kind, upload_id, item_name, status) "
                + "values (?, ?, 'FILE', ?, ?, 'QUEUED')", ownerId, recipientId, uploadId, name);
    }

    public long createFolder(String ownerId, String recipientId, String folderKey, String name) {
        return insert("insert into shares (owner_id, recipient_id, kind, folder_key, item_name, status) "
                + "values (?, ?, 'FOLDER', ?, ?, 'QUEUED')", ownerId, recipientId, folderKey, name);
    }

    private long insert(String sql, Object... args) {
        KeyHolder keys = new GeneratedKeyHolder();
        jdbcTemplate.update(con -> {
            PreparedStatement ps = con.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS);
            for (int i = 0; i < args.length; i++) ps.setObject(i + 1, args[i]);
            return ps;
        }, keys);
        return keys.getKey().longValue();
    }

    /* ------------------------------------------------ status, used by ShareQueue */

    /** One share by id, whoever owns it. For the background worker only. */
    public ShareItem findRef(long shareId) {
        List<ShareItem> found = jdbcTemplate.query(
                "select share_id, kind, item_name, owner_id, folder_key from shares where share_id = ?",
                REF_MAPPER, shareId);
        return found.isEmpty() ? null : found.get(0);
    }

    public void markShared(long shareId) {
        jdbcTemplate.update("update shares set status = 'SHARED' where share_id = ? and status = 'QUEUED'", shareId);
    }

    public void markFailed(long shareId) {
        jdbcTemplate.update("update shares set status = 'FAILED' where share_id = ? and status = 'QUEUED'", shareId);
    }

    /** Shares still waiting, oldest first (picked up again after a restart). */
    public List<Long> findQueuedIds() {
        return jdbcTemplate.queryForList("select share_id from shares where status = 'QUEUED' order by share_id", Long.class);
    }

    /** Sharing the same item again after a failure puts the old row back in the queue. Returns its id, or null. */
    public Long reviveFailed(String ownerId, String recipientId, Long uploadId, String folderKey) {
        List<Long> ids = jdbcTemplate.queryForList(
                "select share_id from shares where owner_id = ? and recipient_id = ? and status = 'FAILED' and "
                        + (uploadId != null ? "upload_id = ?" : "folder_key = ?"),
                Long.class, ownerId, recipientId, uploadId != null ? (Object) uploadId : folderKey);
        if (ids.isEmpty()) return null;
        jdbcTemplate.update("update shares set status = 'QUEUED' where share_id = ?", ids.get(0));
        return ids.get(0);
    }

    /** Things others sent to this user; "username" is the sender. */
    public List<ShareItem> findReceived(String userId) {
        return jdbcTemplate.query(
                "select s.share_id, s.kind, s.item_name, s.status, f.file_size, u.username, s.shared_at "
                        + "from shares s left join files f on f.upload_id = s.upload_id "
                        + "join users u on u.user_id = s.owner_id "
                        + "where s.recipient_id = ? and s.status = 'SHARED' order by s.shared_at desc, s.share_id desc",
                LIST_MAPPER, userId);
    }

    /** Things this user sent; "username" is the recipient. */
    public List<ShareItem> findSent(String userId) {
        return jdbcTemplate.query(
                "select s.share_id, s.kind, s.item_name, s.status, f.file_size, u.username, s.shared_at "
                        + "from shares s left join files f on f.upload_id = s.upload_id "
                        + "join users u on u.user_id = s.recipient_id "
                        + "where s.owner_id = ? order by s.shared_at desc, s.share_id desc",
                LIST_MAPPER, userId);
    }

    /** A share, but only if the user is its sender or its recipient. */
    public ShareItem findAccessible(long shareId, String userId) {
        List<ShareItem> found = jdbcTemplate.query(
                "select share_id, kind, item_name, owner_id, folder_key from shares "
                        + "where share_id = ? and (owner_id = ? or (recipient_id = ? and status = 'SHARED'))",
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

        /** Everything the copy into the recipient's out folder needs. */
    public record CopyJob(String ownerId, String recipientId, Long uploadId, String folderKey) { }

    public CopyJob findCopyJob(long shareId) {
        List<CopyJob> found = jdbcTemplate.query(
                "select owner_id, recipient_id, upload_id, folder_key from shares where share_id = ?",
                (rs, rowNum) -> {
                    long upload = rs.getLong("upload_id");
                    Long uploadId = rs.wasNull() ? null : upload;
                    return new CopyJob(rs.getString("owner_id"), rs.getString("recipient_id"),
                            uploadId, rs.getString("folder_key"));
                },
                shareId);
        return found.isEmpty() ? null : found.get(0);
    }
}
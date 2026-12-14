package com.example.my_drive.dao;

import com.example.my_drive.model.ShareItem;
import com.example.my_drive.model.Stamp;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

/**
 * The shares table: filename, sender, recipient, status and upload_timestamp (the link to files).
 * A share has no id column. It is identified by (recipient, filename); links and checkboxes carry the
 * ShareKey text below instead.
 */
@Repository
public class ShareDAO {

    /** Filters of the history pages. "person" is matched against the other party's username. */
    public record HistoryFilter(LocalDateTime from, LocalDateTime toExclusive, String person,
                                List<ShareKey> ids, String sort, String dir) { }

    /** A share's id in links: 20-digit timestamp + 32-character md5 of its filename + recipient username. */
    public record ShareKey(LocalDateTime stamp, String nameHash, String recipient) {

        private static final Pattern HASH = Pattern.compile("[0-9a-f]{32}");

        public static String token(LocalDateTime stamp, String nameHash, String recipient) {
            return Stamp.text(stamp) + nameHash + recipient;
        }

        /** Null when the text is not a share id. */
        public static ShareKey parse(String token) {
            if (token == null || token.length() <= 52) return null;
            LocalDateTime stamp = Stamp.parse(token.substring(0, 20));
            String hash = token.substring(20, 52);
            if (stamp == null || !HASH.matcher(hash).matches()) return null;
            return new ShareKey(stamp, hash, token.substring(52));
        }
    }

    /** A share waiting in the queue. */
    public record ShareRef(String recipient, String filename) { }

    /** Everything the copy into the recipient's out folder needs. */
    public record CopyJob(String sender, String recipient, LocalDateTime stamp, String filename, boolean folder) { }

    /** A share is a folder share when its filename is not the filename of the file it links to. */
    private static final String SELECT = "select s.upload_timestamp, s.filename, s.sender, s.recipient, s.status, "
            + "md5(s.filename) as name_hash, (s.filename <> f.filename) as is_folder, "
            + "case when s.filename = f.filename then f.file_size else 0 end as file_size";
    private static final String FROM = " from shares s join files f on f.upload_timestamp = s.upload_timestamp";

    private static final String NAME_SQL = "lower(if(s.filename = f.filename, "
            + "substr(substring_index(s.filename, '/', -1), " + (Stamp.PREFIX_LENGTH + 1) + "), "
            + "substring_index(s.filename, '/', -1)))";
    private static final String SIZE_SQL = "case when s.filename = f.filename then f.file_size else 0 end";

    private final JdbcTemplate jdbcTemplate;

    public ShareDAO(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    /** "other" = the column holding the person to show as username ("sender" / "recipient"), or null. */
    private static RowMapper<ShareItem> mapper(String other) {
        return (rs, rowNum) -> {
            ShareItem s = new ShareItem();
            LocalDateTime stamp = rs.getTimestamp("upload_timestamp").toLocalDateTime();
            s.setSharedAt(stamp);
            s.setSourcePath(rs.getString("filename"));
            s.setOwnerName(rs.getString("sender"));
            s.setRecipientName(rs.getString("recipient"));
            s.setStatus(rs.getString("status"));
            s.setFolder(rs.getBoolean("is_folder"));
            s.setFileSize(rs.getLong("file_size"));
            s.setShareId(ShareKey.token(stamp, rs.getString("name_hash"), s.getRecipientName()));
            if ("sender".equals(other)) s.setUsername(s.getOwnerName());
            if ("recipient".equals(other)) s.setUsername(s.getRecipientName());
            return s;
        };
    }

    /* ------------------------------------------------ history pages */

    public int countReceived(String username, HistoryFilter f) {
        return count("recipient", username, f);
    }

    public int countSent(String username, HistoryFilter f) {
        return count("sender", username, f);
    }

    public List<ShareItem> findReceivedPage(String username, HistoryFilter f, int limit, int offset) {
        return findPage("recipient", username, f, limit, offset);
    }

    public List<ShareItem> findSentPage(String username, HistoryFilter f, int limit, int offset) {
        return findPage("sender", username, f, limit, offset);
    }

    /** me = "recipient" (things sent to this person) or "sender" (things this person sent). */
    private int count(String me, String username, HistoryFilter f) {
        List<Object> args = new ArrayList<>();
        Integer n = jdbcTemplate.queryForObject(
                "select count(*)" + FROM + where(me, username, f, args), Integer.class, args.toArray());
        return n == null ? 0 : n;
    }

    private List<ShareItem> findPage(String me, String username, HistoryFilter f, int limit, int offset) {
        String other = "sender".equals(me) ? "recipient" : "sender";
        List<Object> args = new ArrayList<>();
        String sql = SELECT + FROM + where(me, username, f, args) + orderBy(f, other, false) + " limit ? offset ?";
        args.add(limit);
        args.add(offset);
        return jdbcTemplate.query(sql, mapper(other), args.toArray());
    }

    private static String where(String me, String username, HistoryFilter f, List<Object> args) {
        String other = "sender".equals(me) ? "recipient" : "sender";
        StringBuilder w = new StringBuilder(" where s." + me + " = ?");
        args.add(username);
        addDateRange(w, f, args);
        addIds(w, f, args);
        if (f.person() != null && !f.person().isBlank()) {
            w.append(" and lower(s.").append(other).append(") like ? escape '!'");
            args.add(likePattern(f.person()));
        }
        return w.toString();
    }

    private static void addDateRange(StringBuilder w, HistoryFilter f, List<Object> args) {
        if (f.from() != null) {
            w.append(" and s.upload_timestamp >= ?");
            args.add(Timestamp.valueOf(f.from()));
        }
        if (f.toExclusive() != null) {
            w.append(" and s.upload_timestamp < ?");
            args.add(Timestamp.valueOf(f.toExclusive()));
        }
    }

    private static void addIds(StringBuilder w, HistoryFilter f, List<Object> args) {
        if (f.ids() == null || f.ids().isEmpty()) return;
        w.append(" and (");
        for (int i = 0; i < f.ids().size(); i++) {
            ShareKey k = f.ids().get(i);
            if (i > 0) w.append(" or ");
            w.append("(s.upload_timestamp = ? and s.recipient = ? and md5(s.filename) = ?)");
            args.add(Timestamp.valueOf(k.stamp()));
            args.add(k.recipient());
            args.add(k.nameHash());
        }
        w.append(")");
    }

    private static String orderBy(HistoryFilter f, String other, boolean report) {
        String dir = "asc".equals(f.dir()) ? "asc" : "desc";
        String col = switch (f.sort() == null ? "" : f.sort()) {
            case "date"      -> "s.upload_timestamp";
            case "name"      -> NAME_SQL;
            case "size"      -> SIZE_SQL;                         // folders count as 0
            case "status"    -> "s.status";                       // QUEUED < SHARED, same as the labels
            case "person"    -> report ? null : "lower(s." + other + ")";
            case "owner"     -> report ? "lower(s.sender)" : null;
            case "recipient" -> report ? "lower(s.recipient)" : null;
            default          -> null;
        };
        if (col == null) return " order by s.upload_timestamp desc, s.recipient desc, s.filename desc";
        String tie = "s.upload_timestamp".equals(col) ? "" : ", s.upload_timestamp desc";
        return " order by " + col + " " + dir + tie + ", s.recipient " + dir + ", s.filename " + dir;
    }

    /** "contains" pattern for LIKE ... ESCAPE '!', with the user's own % and _ made literal. */
    private static String likePattern(String text) {
        String escaped = text.trim().toLowerCase().replace("!", "!!").replace("%", "!%").replace("_", "!_");
        return "%" + escaped + "%";
    }

    /* ------------------------------------------------ admin report: every share */

    public int countAll(HistoryFilter f) {
        List<Object> args = new ArrayList<>();
        Integer n = jdbcTemplate.queryForObject(
                "select count(*)" + FROM + reportWhere(f, args), Integer.class, args.toArray());
        return n == null ? 0 : n;
    }

    /** Every share, whoever sent it. The person filter matches sender or recipient. */
    public List<ShareItem> findAllPage(HistoryFilter f, int limit, int offset) {
        List<Object> args = new ArrayList<>();
        String sql = SELECT + FROM + reportWhere(f, args) + orderBy(f, null, true) + " limit ? offset ?";
        args.add(limit);
        args.add(offset);
        return jdbcTemplate.query(sql, mapper(null), args.toArray());
    }

    private static String reportWhere(HistoryFilter f, List<Object> args) {
        StringBuilder w = new StringBuilder(" where 1 = 1");
        addDateRange(w, f, args);
        addIds(w, f, args);
        if (f.person() != null && !f.person().isBlank()) {
            w.append(" and (lower(s.sender) like ? escape '!' or lower(s.recipient) like ? escape '!')");
            String pattern = likePattern(f.person());
            args.add(pattern);
            args.add(pattern);
        }
        return w.toString();
    }

    /* ------------------------------------------------ creating and finishing shares */

    /** New shares start as QUEUED; ShareQueue marks them SHARED. Throws DuplicateKeyException if it already exists. */
    public void create(String sender, String recipient, LocalDateTime stamp, String filename) {
        jdbcTemplate.update("insert into shares (upload_timestamp, filename, sender, recipient, status) "
                + "values (?, ?, ?, ?, 'QUEUED')", Timestamp.valueOf(stamp), filename, sender, recipient);
    }

    public void markShared(String recipient, String filename) {
        jdbcTemplate.update("update shares set status = 'SHARED' where recipient = ? and filename = ? "
                + "and status = 'QUEUED'", recipient, filename);
    }

    /** A share whose copy could not be made is removed, so the sender can simply share it again. */
    public void deleteQueued(String recipient, String filename) {
        jdbcTemplate.update("delete from shares where recipient = ? and filename = ? and status = 'QUEUED'",
                recipient, filename);
    }

    /** Shares still waiting, oldest first (picked up again after a restart). */
    public List<ShareRef> findQueued() {
        return jdbcTemplate.query("select recipient, filename from shares where status = 'QUEUED' "
                        + "order by upload_timestamp",
                (rs, rowNum) -> new ShareRef(rs.getString("recipient"), rs.getString("filename")));
    }

    public CopyJob findCopyJob(String recipient, String filename) {
        List<CopyJob> found = jdbcTemplate.query(
                "select s.sender, s.recipient, s.upload_timestamp, s.filename, (s.filename <> f.filename) as is_folder"
                        + FROM + " where s.recipient = ? and s.filename = ?",
                (rs, rowNum) -> new CopyJob(rs.getString("sender"), rs.getString("recipient"),
                        rs.getTimestamp("upload_timestamp").toLocalDateTime(), rs.getString("filename"),
                        rs.getBoolean("is_folder")),
                recipient, filename);
        return found.isEmpty() ? null : found.get(0);
    }

    /* ------------------------------------------------ lists and access */

    /** Things others sent to this person (finished shares only); "username" is the sender. */
    public List<ShareItem> findReceived(String username) {
        return jdbcTemplate.query(SELECT + FROM + " where s.recipient = ? and s.status = 'SHARED' "
                + "order by s.upload_timestamp desc, s.filename desc", mapper("sender"), username);
    }

    /** Things this person sent; "username" is the recipient. */
    public List<ShareItem> findSent(String username) {
        return jdbcTemplate.query(SELECT + FROM + " where s.sender = ? "
                + "order by s.upload_timestamp desc, s.filename desc", mapper("recipient"), username);
    }

    /** A share, but only if the person is its sender or its recipient (who needs it finished). */
    public ShareItem findAccessible(ShareKey key, String username) {
        List<ShareItem> found = jdbcTemplate.query(
                SELECT + FROM + " where s.upload_timestamp = ? and s.recipient = ? and md5(s.filename) = ? "
                        + "and (s.sender = ? or (s.recipient = ? and s.status = 'SHARED'))",
                mapper(null), Timestamp.valueOf(key.stamp()), key.recipient(), key.nameHash(), username, username);
        return found.isEmpty() ? null : found.get(0);
    }

    public int deleteByKeyAndSender(ShareKey key, String sender) {
        return jdbcTemplate.update("delete from shares where upload_timestamp = ? and recipient = ? "
                        + "and md5(filename) = ? and sender = ?",
                Timestamp.valueOf(key.stamp()), key.recipient(), key.nameHash(), sender);
    }

    public long countByStatus(String sender, String status) {
        Long n = jdbcTemplate.queryForObject(
                "select count(*) from shares where sender = ? and status = ?", Long.class, sender, status);
        return n == null ? 0 : n;
    }

    /* ------------------------------------------------ keeping folder shares alive */

    private static final String NEXT_ANCHOR = "(select min(g.upload_timestamp) from files g "
            + "where g.uploaded_by = s.sender "
            + "and left(g.filename, char_length(s.filename) + 1) = concat(s.filename, '/') "
            + "and g.upload_timestamp <> s.upload_timestamp)";

    /**
     * Call BEFORE deleting a file. A folder share points at one file inside the folder; if that is the file
     * about to go and the folder still holds others, the share moves to another one instead of being
     * deleted with it (ON DELETE CASCADE). File shares are not touched.
     */
    public int reanchorFolderShares(LocalDateTime stamp) {
        return jdbcTemplate.update(
                "update shares s join files cur on cur.upload_timestamp = s.upload_timestamp "
                        + "set s.upload_timestamp = " + NEXT_ANCHOR
                        + " where s.upload_timestamp = ? and s.filename <> cur.filename and " + NEXT_ANCHOR
                        + " is not null",
                Timestamp.valueOf(stamp));
    }

    /** After an account folder is renamed: swaps the start of every saved path (prefixes end with "/"). */
    public int rewritePathPrefix(String oldPrefix, String newPrefix) {
        int len = oldPrefix.codePointCount(0, oldPrefix.length());
        return jdbcTemplate.update(
                "update shares set filename = concat(?, substring(filename, ?)) "
                        + "where binary left(filename, ?) = binary ?",
                newPrefix, len + 1, len, oldPrefix);
    }
}
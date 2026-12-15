package com.example.my_drive.dao;

import com.example.my_drive.model.FileUpload;
import com.example.my_drive.model.Stamp;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * The files table. People are identified by username; files by their upload timestamp.
 *
 * An uploaded folder is one row of its own: the same columns, with filename = the folder's full path ending
 * in "/" and file_size = the total of the files uploaded into it. Every query for real files therefore says
 * "filename not like '%/'".
 */
@Repository
public class FileDAO {

    public static final String UPLOADED = "UPLOADED";
    public static final String DELETED = "DELETED";
    public static final String OVERWRITTEN = "OVERWRITTEN";

    /**
     * What an Upload history query looks at. username null = every user. status null = both statuses.
     * stamps (optional) = only these rows. sort must be one of date, name, size, person, ip, status.
     * nameOffset = Stamp.PREFIX_LENGTH + 1, so "name" sorts by the name a person gave, not the stored prefix.
     */
    public record HistoryFilter(String username, String person, LocalDateTime from, LocalDateTime to,
                                String status, List<LocalDateTime> stamps,
                                String sort, boolean asc, int nameOffset) { }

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

    /** Every file one person still has (status UPLOADED), newest first. No deleted files, no folder rows. */
    public List<FileUpload> findByUploadedBy(String username) {
        return jdbcTemplate.query(
                "select " + COLUMNS + " from files where uploaded_by = ? and status = 'UPLOADED' "
                        + "and filename not like '%/' order by upload_timestamp desc",
                MAPPER, username);
    }

    /** A live file (status UPLOADED) or null: a DELETED file or a folder row is "not found" to everything that uses this. */
    public FileUpload findByUploadedByAndTimestamp(String username, LocalDateTime stamp) {
        List<FileUpload> files = jdbcTemplate.query(
                "select " + COLUMNS + " from files where uploaded_by = ? and upload_timestamp = ? "
                        + "and status = 'UPLOADED' and filename not like '%/'",
                MAPPER, username, Timestamp.valueOf(stamp));
        return files.isEmpty() ? null : files.get(0);
    }

    /** Files of one person that are smaller than the given size (in bytes). */
    public List<FileUpload> findSmallerThan(String username, long minSize) {
        return jdbcTemplate.query(
                "select " + COLUMNS + " from files where uploaded_by = ? and file_size < ? and status = 'UPLOADED' "
                        + "and filename not like '%/' order by upload_timestamp",
                MAPPER, username, minSize);
    }

    /** A user's delete: the row stays (name, uploader, IP, size, timestamp) with status DELETED. Files and folder rows. */
    public int markDeleted(String username, LocalDateTime stamp) {
        return jdbcTemplate.update(
                "update files set status = 'DELETED' where uploaded_by = ? and upload_timestamp = ? and status = 'UPLOADED'",
                username, Timestamp.valueOf(stamp));
    }

    /** Only for undoing a half-finished share copy or upload (the row was never a real upload). */
    public int deleteByUploadedByAndFilename(String username, String filename) {
        return jdbcTemplate.update("delete from files where uploaded_by = ? and filename = ?", username, filename);
    }

    /** Only for undoing a folder row whose first file failed to upload. */
    public int removeRow(String username, LocalDateTime stamp) {
        return jdbcTemplate.update("delete from files where uploaded_by = ? and upload_timestamp = ?",
                username, Timestamp.valueOf(stamp));
    }

    /** After an account folder is renamed: swaps the start of every saved path (prefixes end with "/"). */
    public int rewritePathPrefix(String oldPrefix, String newPrefix) {
        int len = oldPrefix.codePointCount(0, oldPrefix.length());
        return jdbcTemplate.update(
                "update files set filename = concat(?, substring(filename, ?)) "
                        + "where binary left(filename, ?) = binary ?",
                newPrefix, len + 1, len, oldPrefix);
    }

    /** A live file in one folder with exactly this name. dirPrefix = folder's full path ending in "/". */
    public FileUpload findLiveByName(String username, String dirPrefix, String fileName) {
        int dirLen = dirPrefix.codePointCount(0, dirPrefix.length());
        List<FileUpload> rows = jdbcTemplate.query(
                "select " + COLUMNS + " from files where uploaded_by = ? and status = 'UPLOADED' "
                        + "and filename not like '%/' and binary left(filename, ?) = binary ? "
                        + "and locate('/', substring(filename, ?, ?)) = 0 "      // the timestamp part sits directly in this folder
                        + "and binary substring(filename, ?) = binary ? limit 1",
                MAPPER, username, dirLen, dirPrefix,
                dirLen + 1, Stamp.PREFIX_LENGTH,
                dirLen + Stamp.PREFIX_LENGTH + 1, fileName);
        return rows.isEmpty() ? null : rows.get(0);
    }

    /** The old version of a file that was replaced by a new upload: the row stays, with status OVERWRITTEN. */
    public int markOverwritten(String username, LocalDateTime stamp) {
        return jdbcTemplate.update(
                "update files set status = 'OVERWRITTEN' where uploaded_by = ? and upload_timestamp = ? and status = 'UPLOADED'",
                username, Timestamp.valueOf(stamp));
    }

    /** How many files a person has (folder rows are not counted); with a status, only those with that status. */
    public long count(String username, String status) {
        Long n = status == null
                ? jdbcTemplate.queryForObject(
                        "select count(*) from files where uploaded_by = ? and filename not like '%/'",
                        Long.class, username)
                : jdbcTemplate.queryForObject(
                        "select count(*) from files where uploaded_by = ? and status = ? and filename not like '%/'",
                        Long.class, username, status);
        return n == null ? 0 : n;
    }

    /* ------------------------------------------------------------ folder rows */

    /** The live (UPLOADED) row of this folder, by its full path ending in "/", or null. */
    public FileUpload findLiveFolder(String username, String folderPath) {
        List<FileUpload> rows = jdbcTemplate.query(
                "select " + COLUMNS + " from files where uploaded_by = ? and status = 'UPLOADED' "
                        + "and binary filename = binary ?",
                MAPPER, username, folderPath);
        return rows.isEmpty() ? null : rows.get(0);
    }

    /** Every live folder row of one person. */
    public List<FileUpload> findLiveFolders(String username) {
        return jdbcTemplate.query(
                "select " + COLUMNS + " from files where uploaded_by = ? and status = 'UPLOADED' "
                        + "and filename like '%/'",
                MAPPER, username);
    }

    /** How many live files lie under a folder path (which ends in "/"). */
    public long countLiveFilesUnder(String username, String folderPath) {
        int len = folderPath.codePointCount(0, folderPath.length());
        Long n = jdbcTemplate.queryForObject(
                "select count(*) from files where uploaded_by = ? and status = 'UPLOADED' "
                        + "and filename not like '%/' and binary left(filename, ?) = binary ?",
                Long.class, username, len, folderPath);
        return n == null ? 0 : n;
    }

    /** A file was uploaded into a folder: its size goes into the folder row's total. */
    public int addToSize(String username, LocalDateTime stamp, long bytes) {
        return jdbcTemplate.update(
                "update files set file_size = file_size + ? where uploaded_by = ? and upload_timestamp = ?",
                bytes, username, Timestamp.valueOf(stamp));
    }

    /* ------------------------------------------------------------ upload history */

    /**
     * One page of history rows (UPLOADED and DELETED, files and folders), filtered and sorted as the filter says.
     * Only real uploads: shared copies in a recipient's out folder (no IP address) are not listed.
     */
    public List<FileUpload> searchHistory(HistoryFilter f, int limit, int offset) {
        List<Object> args = new ArrayList<>();
        String sql = "select " + COLUMNS + " from files f" + where(f, args) + orderBy(f) + " limit ? offset ?";
        args.add(limit);
        args.add(offset);
        return jdbcTemplate.query(sql, MAPPER, args.toArray());
    }

    public int countHistory(HistoryFilter f) {
        List<Object> args = new ArrayList<>();
        Integer n = jdbcTemplate.queryForObject("select count(*) from files f" + where(f, args),
                Integer.class, args.toArray());
        return n == null ? 0 : n;
    }

    private static String where(HistoryFilter f, List<Object> args) {
        StringBuilder sql = new StringBuilder(" where 1 = 1");
        // Upload history = what people uploaded from their own devices. Those rows always carry the client's IP.
        // Copies made by sharing (FileService.copyToOut) are saved without one, so they are left out here.
        sql.append(" and f.ip_address is not null and f.ip_address <> ''");
        // A folder row is always listed. A file is hidden when it lies inside an uploaded folder:
        // while that folder is live every file in it belongs to it, and once it is deleted so do its deleted files.
        sql.append(" and (f.filename like '%/' or not exists (select 1 from files d")
           .append(" where d.uploaded_by = f.uploaded_by and d.filename like '%/'")
           .append(" and (d.status = 'UPLOADED' or f.status <> 'UPLOADED')")
           .append(" and binary left(f.filename, char_length(d.filename)) = binary d.filename))");
        if (f.username() != null) {
            sql.append(" and f.uploaded_by = ?");
            args.add(f.username());
        }
        if (f.person() != null && !f.person().isBlank()) {
            sql.append(" and instr(f.uploaded_by, ?) > 0");          // plain contains, no wildcards
            args.add(f.person().trim());
        }
        if (f.from() != null) {
            sql.append(" and f.upload_time >= ?");
            args.add(Timestamp.valueOf(f.from()));
        }
        if (f.to() != null) {
            sql.append(" and f.upload_time < ?");
            args.add(Timestamp.valueOf(f.to()));
        }
        if (f.status() != null) {
            sql.append(" and f.status = ?");
            args.add(f.status());
        }
        if (f.stamps() != null) {
            if (f.stamps().isEmpty()) {
                sql.append(" and 1 = 0");
            } else {
                sql.append(" and f.upload_timestamp in (")
                   .append(String.join(",", Collections.nCopies(f.stamps().size(), "?"))).append(")");
                f.stamps().forEach(t -> args.add(Timestamp.valueOf(t)));
            }
        }
        return sql.toString();
    }

    /** The sort key is a fixed list (never user text), so it is safe to put into the SQL. */
    private static String orderBy(HistoryFilter f) {
        String dir = f.asc() ? "asc" : "desc";
        String key = switch (f.sort()) {
            case "name"   -> "lower(case when f.filename like '%/' "
                             + "then substring_index(substring_index(f.filename, '/', -2), '/', 1) "
                             + "else substring(substring_index(f.filename, '/', -1), " + f.nameOffset() + ") end)";
            case "size"   -> "f.file_size";
            case "person" -> "f.uploaded_by";
            case "ip"     -> "f.ip_address";
            case "status" -> "f.status";
            default       -> "f.upload_timestamp";
        };
        return " order by " + key + " " + dir + ", f.upload_timestamp " + dir;
    }
}
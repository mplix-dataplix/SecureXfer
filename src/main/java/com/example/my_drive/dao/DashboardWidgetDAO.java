package com.example.my_drive.dao;

import com.example.my_drive.model.ProductInfo;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Reads for the admin dashboard cards. */
@Repository
public class DashboardWidgetDAO {

    private final JdbcTemplate jdbcTemplate;

    public DashboardWidgetDAO(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    /** The product_info table (at most 20 rows, by service tag). */
    public List<ProductInfo> findProducts() {
        return jdbcTemplate.query(
                "select service_tag, customer, customer_address, maker, model, serial_number, software_version "
                        + "from product_info order by service_tag limit 20",
                (rs, rowNum) -> new ProductInfo(rs.getString("service_tag"), rs.getString("customer"),
                        rs.getString("customer_address"), rs.getString("maker"), rs.getString("model"),
                        rs.getString("serial_number"), rs.getString("software_version")));
    }

    /** How many machines in product_info run each software version, newest version string first. */
    public Map<String, Long> machinesPerVersion() {
        Map<String, Long> perVersion = new LinkedHashMap<>();
        jdbcTemplate.query(
                "select software_version, count(*) as n from product_info "
                        + "group by software_version order by software_version desc",
                rs -> { perVersion.put(rs.getString("software_version"), rs.getLong("n")); });
        return perVersion;
    }

    /** Every share on the system with this status (QUEUED or SHARED). */
    public long countShares(String status) {
        Long n = jdbcTemplate.queryForObject("select count(*) from shares where status = ?", Long.class, status);
        return n == null ? 0 : n;
    }

    /** Accounts that cannot sign in (enabled = false). */
    public List<String> findLockedUsernames() {
        return jdbcTemplate.queryForList("select username from users where enabled = false order by username",
                String.class);
    }

    /** One number from a "select count(*)" or "select sum(...)" with no parameters from the person. */
    public long number(String sql, Object... args) {
        Long n = jdbcTemplate.queryForObject(sql, Long.class, args);
        return n == null ? 0 : n;
    }

    public record Uploader(String name, long files, long bytes) { }

    /** Bytes uploaded per day since the given time (same rule as uploadsPerDay). */
    public Map<LocalDate, Long> bytesPerDay(LocalDateTime since) {
        Map<LocalDate, Long> perDay = new HashMap<>();
        jdbcTemplate.query(
                "select date(upload_time) as day, sum(file_size) as n from files "
                        + "where ip_address is not null and ip_address <> '' and upload_time >= ? "
                        + "group by date(upload_time)",
                rs -> { perDay.put(rs.getDate("day").toLocalDate(), rs.getLong("n")); },
                Timestamp.valueOf(since));
        return perDay;
    }

    public List<Uploader> topUploaders(LocalDateTime since) {
        return jdbcTemplate.query(
                "select uploaded_by, count(*) as n, sum(file_size) as bytes from files "
                        + "where ip_address is not null and ip_address <> '' and upload_time >= ? "
                        + "group by uploaded_by order by n desc, bytes desc limit 5",
                (rs, rowNum) -> new Uploader(rs.getString("uploaded_by"), rs.getLong("n"), rs.getLong("bytes")),
                Timestamp.valueOf(since));
    }

    /** When each real upload since the given time happened (for the heatmap). */
    public List<LocalDateTime> uploadTimes(LocalDateTime since) {
        return jdbcTemplate.query(
                "select upload_time from files where ip_address is not null and ip_address <> '' and upload_time >= ?",
                (rs, n) -> rs.getTimestamp("upload_time").toLocalDateTime(), Timestamp.valueOf(since));
    }

    /**
     * Real uploads per day since the given time (shared copies carry no IP address and are left out,
     * the same rule as Upload history). Days with no upload are simply missing from the map.
     */
    public Map<LocalDate, Long> uploadsPerDay(LocalDateTime since) {
        Map<LocalDate, Long> perDay = new HashMap<>();
        jdbcTemplate.query(
                "select date(upload_time) as day, count(*) as n from files "
                        + "where ip_address is not null and ip_address <> '' and upload_time >= ? "
                        + "group by date(upload_time)",
                rs -> { perDay.put(rs.getDate("day").toLocalDate(), rs.getLong("n")); },
                Timestamp.valueOf(since));
        return perDay;
    }
}
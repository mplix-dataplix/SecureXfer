package com.example.my_drive.dao;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public class DashboardLayoutDAO {

    public record Row(String widget, int position, int width, boolean visible, int height) { }

    private final JdbcTemplate jdbcTemplate;

    public DashboardLayoutDAO(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    public List<Row> find(String owner) {
        return jdbcTemplate.query("select widget, position, width, visible, height from dashboard_layout where user_id = ?",
                (rs, n) -> new Row(rs.getString("widget"), rs.getInt("position"), rs.getInt("width"),
                        rs.getBoolean("visible"), rs.getInt("height")),
                owner);
    }

    public void delete(String owner) {
        jdbcTemplate.update("delete from dashboard_layout where user_id = ?", owner);
    }

    public void insert(String owner, Row row) {
        jdbcTemplate.update("insert into dashboard_layout (user_id, widget, position, width, visible, height) "
                + "values (?, ?, ?, ?, ?, ?)", owner, row.widget(), row.position(), row.width(), row.visible(), row.height());
    }
}
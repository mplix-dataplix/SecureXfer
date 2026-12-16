package com.example.my_drive.dao;

import com.example.my_drive.model.Role;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public class RoleDAO {

    /** The role given to people who register themselves. */
    public static final String DEFAULT_ROLE = "USER";

    private static final RowMapper<Role> ROLE_MAPPER = (rs, rowNum) ->
            new Role(rs.getLong("role_id"), rs.getString("name"));

    private final JdbcTemplate jdbcTemplate;

    public RoleDAO(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    public List<Role> findAll() {
        return jdbcTemplate.query("select role_id, name from roles order by name", ROLE_MAPPER);
    }

    public Role findByName(String name) {
        List<Role> roles = jdbcTemplate.query(
                "select role_id, name from roles where name = ?", ROLE_MAPPER, name);
        return roles.isEmpty() ? null : roles.get(0);
    }
}
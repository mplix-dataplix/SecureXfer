package com.example.my_drive.dao;

import com.example.my_drive.model.Permission;
import com.example.my_drive.model.Role;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowCallbackHandler;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.util.EnumSet;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

@Repository
public class RoleDAO {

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

    /** Every role (by name, A to Z) with what it may do. A role that may do nothing extra maps to an empty set. */
    public Map<String, Set<Permission>> permissionsByRole() {
        Map<String, Set<Permission>> result = new LinkedHashMap<>();
        jdbcTemplate.query("select r.name, rp.permission from roles r "
                        + "left join role_permissions rp on rp.role_id = r.role_id order by r.name",
                (RowCallbackHandler) rs -> {
                    Set<Permission> set = result.computeIfAbsent(rs.getString("name"),
                            name -> EnumSet.noneOf(Permission.class));
                    Permission p = Permission.parse(rs.getString("permission"));
                    if (p != null) set.add(p);
                });
        return result;
    }

    /** How many accounts hold each role. */
    public Map<String, Integer> userCounts() {
        Map<String, Integer> result = new HashMap<>();
        jdbcTemplate.query("select r.name, count(ur.user_id) as n from roles r "
                        + "left join user_roles ur on ur.role_id = r.role_id group by r.role_id, r.name",
                (RowCallbackHandler) rs -> result.put(rs.getString("name"), rs.getInt("n")));
        return result;
    }

    /** Usernames of everyone who holds the role. */
    public List<String> findUsernames(String roleName) {
        return jdbcTemplate.queryForList("select u.username from users u "
                + "join user_roles ur on ur.user_id = u.user_id "
                + "join roles r on r.role_id = ur.role_id where r.name = ?", String.class, roleName);
    }

    /** Throws DataIntegrityViolationException if the name is taken. */
    public void create(String name) {
        jdbcTemplate.update("insert into roles (name) values (?)", name);
    }

    public int delete(String name) {
        return jdbcTemplate.update("delete from roles where name = ?", name);
    }

    /** Replaces what the role may do, all or nothing. */
    @Transactional
    public void setPermissions(String roleName, Set<Permission> permissions) {
        jdbcTemplate.update("delete from role_permissions where role_id = (select role_id from roles where name = ?)",
                roleName);
        for (Permission p : permissions) {
            jdbcTemplate.update("insert into role_permissions (role_id, permission) "
                    + "select role_id, ? from roles where name = ?", p.name(), roleName);
        }
    }
}

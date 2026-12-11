package com.example.my_drive.dao;
import com.example.my_drive.model.Role;
import com.example.my_drive.model.User;
import com.example.my_drive.model.UserOption;
import com.example.my_drive.model.UserRow;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;
import java.sql.Timestamp;
import java.util.List;

@Repository
public class UserDAO {

    private static final RowMapper<User> USER_MAPPER=(rs, rowNum) ->
            new User(rs.getString("user_id"),rs.getString("username"),rs.getString("password_hash"),
                    Role.valueOf(rs.getString("role")),rs.getBoolean("enabled"),
                    rs.getString("in_path"),rs.getString("out_path"),
                    rs.getLong("min_size"),rs.getLong("max_size"),
                    rs.getString("allowed_extensions"),rs.getString("blocked_extensions"));

    private static final String COLUMNS="user_id, username, password_hash, role, enabled, in_path, out_path, "
            + "min_size, max_size, allowed_extensions, blocked_extensions";

    /** Every new account is added to this protocol. */
    public static final String DEFAULT_PROTOCOL="HTTP";
    private final JdbcTemplate jdbcTemplate;


    public UserDAO(JdbcTemplate jdbcTemplate)
    {
        this.jdbcTemplate=jdbcTemplate;
    }


    public User findByUsername(String username) 
    {
        List<User> users=jdbcTemplate.query("select "+COLUMNS+" from users where username = ?",USER_MAPPER,username);
        return users.isEmpty() ? null:users.get(0);
    }

    public User findById(String userId) {
        List<User> users = jdbcTemplate.query("select " + COLUMNS + " from users where user_id = ?", USER_MAPPER, userId);
        return users.isEmpty() ? null : users.get(0);
    }

    public List<UserRow> findAllRows() {
        return jdbcTemplate.query(
                "select user_id, username, role, enabled, created_at from users order by username",
                (rs, rowNum) -> {
                    Timestamp created = rs.getTimestamp("created_at");
                    return new UserRow(rs.getString("user_id"), rs.getString("username"), rs.getString("role"),
                            !rs.getBoolean("enabled"), created == null ? null : created.toLocalDateTime());
                });
    }

    public void setEnabled(String userId, boolean enabled) {
        jdbcTemplate.update("update users set enabled = ? where user_id = ?", enabled, userId);
    }

    public void updateProfile(String userId, String username, String role) {
        jdbcTemplate.update("update users set username = ?, role = ? where user_id = ?", username, role, userId);
    }

    /** Their files and shares go with them (ON DELETE CASCADE in the schema). */
    public int delete(String userId) {
        return jdbcTemplate.update("delete from users where user_id = ?", userId);
    }

    public List<UserOption> findOptions(String excludeUserId) {
        return jdbcTemplate.query(
                "select user_id, username from users where user_id <> ? order by username",
                (rs, rowNum) -> new UserOption(rs.getString("user_id"), rs.getString("username")),
                excludeUserId);
    }

    public boolean exists(String userId) {
        Integer count = jdbcTemplate.queryForObject(
                "select count(*) from users where user_id = ?", Integer.class, userId);
        return count != null && count > 0;
    }



    /** Saves the account and adds it to the HTTP protocol, both or neither. */
    @Transactional
    public void save(User user)
     {
        jdbcTemplate.update("insert into users (user_id, username, password_hash, role, in_path, out_path, "
                        + "min_size, max_size, allowed_extensions, blocked_extensions) "
                        + "values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                user.getUserId(),user.getUsername(),user.getPassword(),user.getRole().name(),
                user.getInPath(),user.getOutPath(),user.getMinSize(),user.getMaxSize(),
                user.getAllowedExtensions(),user.getBlockedExtensions());
        addProtocol(user.getUserId(),DEFAULT_PROTOCOL);
    }

    public void addProtocol(String userId,String protocol) {
        jdbcTemplate.update("insert ignore into user_protocols (user_id, protocol) values (?, ?)",userId,protocol);
    }

    public List<String> findProtocols(String userId) {
        return jdbcTemplate.queryForList("select protocol from user_protocols where user_id = ? order by protocol",
                String.class,userId);
    }

    /** The full paths of the in and out folders. */
    public void updatePaths(String userId,String inPath,String outPath) {
        jdbcTemplate.update("update users set in_path = ?, out_path = ? where user_id = ?",inPath,outPath,userId);
    }

        public List<String[]> findAllIdAndUsername() {
        return jdbcTemplate.query("select user_id, username from users",
                (rs, rowNum) -> new String[]{rs.getString(1), rs.getString(2)});
    }


    public void updatePassword(String userId,String passwordHash) {
        jdbcTemplate.update("update users set password_hash = ? where user_id = ?",passwordHash,userId);
    }


    @Transactional
    public void saveSettings(String userId, List<String> protocols, long minSize, long maxSize,
                            String allowedExtensions, String blockedExtensions) {
        jdbcTemplate.update("update users set min_size = ?, max_size = ?, allowed_extensions = ?, "
                        + "blocked_extensions = ? where user_id = ?",
                minSize, maxSize, allowedExtensions, blockedExtensions, userId);
        jdbcTemplate.update("delete from user_protocols where user_id = ?", userId);
        for (String protocol : protocols) {
            addProtocol(userId, protocol);
        }
    }

}
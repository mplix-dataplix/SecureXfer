package com.example.my_drive.dao;
import com.example.my_drive.model.Role;
import com.example.my_drive.model.User;
import com.example.my_drive.model.UserOption;
import com.example.my_drive.model.UserRow;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;
import java.sql.Timestamp;
import java.util.List;

@Repository
public class UserDAO {

    private static final RowMapper<User> USER_MAPPER=(rs, rowNum) ->
            new User(rs.getString("user_id"),rs.getString("username"),rs.getString("password_hash"),Role.valueOf(rs.getString("role")),rs.getBoolean("locked"));

   
    private static final String COLUMNS="user_id, username, password_hash, role, locked";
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
                "select user_id, username, role, locked, created_at from users order by username",
                (rs, rowNum) -> {
                    Timestamp created = rs.getTimestamp("created_at");
                    return new UserRow(rs.getString("user_id"), rs.getString("username"), rs.getString("role"),
                            rs.getBoolean("locked"), created == null ? null : created.toLocalDateTime());
                });
    }

    public void setLocked(String userId, boolean locked) {
        jdbcTemplate.update("update users set locked = ? where user_id = ?", locked, userId);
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



    public void save(User user)
     {
        jdbcTemplate.update("insert into users (user_id, username, password_hash, role) values (?, ?, ?, ?)",user.getUserId(),user.getUsername(),user.getPassword(),user.getRole().name());
    }

        public List<String[]> findAllIdAndUsername() {
        return jdbcTemplate.query("select user_id, username from users",
                (rs, rowNum) -> new String[]{rs.getString(1), rs.getString(2)});
    }


    public void updatePassword(String userId,String passwordHash) {
        jdbcTemplate.update("update users set password_hash = ? where user_id = ?",passwordHash,userId);
    }

}
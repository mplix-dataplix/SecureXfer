package com.example.my_drive.dao;
import com.example.my_drive.model.Role;
import com.example.my_drive.model.User;
import com.example.my_drive.model.UserOption;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;
import java.util.List;

@Repository
public class UserDAO {

    private static final RowMapper<User> USER_MAPPER=(rs, rowNum) ->
            new User(rs.getString("user_id"),rs.getString("username"),rs.getString("password_hash"),Role.valueOf(rs.getString("role")));

   
    private static final String COLUMNS="user_id, username,password_hash, role";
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


    public void updatePassword(String userId,String passwordHash) {
        jdbcTemplate.update("update users set password_hash = ? where user_id = ?",passwordHash,userId);
    }

}
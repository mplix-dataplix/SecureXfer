package com.example.my_drive.dao;

import com.example.my_drive.model.User;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;
import java.util.List;

@Repository
public class UserDAO {

    private static final RowMapper<User> USER_MAPPER=(rs, rowNum) ->
            new User(rs.getString("user_id"),rs.getString("username"),rs.getString("email"),rs.getString("password_hash"));

    private final JdbcTemplate jdbcTemplate;


    public UserDAO(JdbcTemplate jdbcTemplate)
    {
        this.jdbcTemplate=jdbcTemplate;
    }


    public User findByUsername(String username) 
    {
        List<User> users=jdbcTemplate.query("select user_id, username, email, password_hash from users where username = ?",USER_MAPPER,username);
        return users.isEmpty() ? null:users.get(0);
    }

    public User findByEmail(String email)
    {
        List<User> users=jdbcTemplate.query("select user_id, username, email, password_hash from users where email = ?",USER_MAPPER,email);
        return users.isEmpty() ? null:users.get(0);
    }

    public void save(User user)
     {
        jdbcTemplate.update("insert into users (user_id, username, email, password_hash) values (?, ?, ?, ?)",user.getUserId(),user.getUsername(),user.getEmail(),user.getPassword());
    }

    public void updatePassword(String userId,String passwordHash) {
        jdbcTemplate.update("update users set password_hash = ? where user_id = ?",passwordHash,userId);
    }

}
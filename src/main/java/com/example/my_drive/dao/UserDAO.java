package com.example.my_drive.dao;
import com.example.my_drive.model.Permission;
import com.example.my_drive.model.User;
import com.example.my_drive.model.UserOption;
import com.example.my_drive.model.UserRow;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Statement;
import java.sql.PreparedStatement;
import java.sql.Timestamp;
import java.util.List;
import java.util.Set;

@Repository
public class UserDAO {

    private static final RowMapper<User> USER_MAPPER=(rs, rowNum) -> {
        String roles=rs.getString("roles");
        return new User(rs.getString("user_id"),rs.getString("username"),rs.getString("password_hash"),
                roles==null ? Set.of() : Set.of(roles.split(",")),
                rs.getBoolean("enabled"),
                rs.getString("in_path"),rs.getString("out_path"),
                rs.getLong("min_size"),rs.getLong("max_size"),
                rs.getString("allowed_extensions"),rs.getString("blocked_extensions"),
                Permission.parseAll(rs.getString("permissions")));
    };

    private static final String ROLE_JOIN=" left join user_roles ur on ur.user_id = u.user_id"
            + " left join roles r on r.role_id = ur.role_id";

    /** Only the single-user query joins this: it multiplies rows, so names are read with DISTINCT. */
    private static final String PERMISSION_JOIN=" left join role_permissions rp on rp.role_id = r.role_id";

    private static final String SELECT_USER="select u.user_id, u.username, u.password_hash, u.enabled, u.in_path, "
            + "u.out_path, u.min_size, u.max_size, u.allowed_extensions, u.blocked_extensions, "
            + "group_concat(distinct r.name) as roles, group_concat(distinct rp.permission) as permissions "
            + "from users u" + ROLE_JOIN + PERMISSION_JOIN;

    /** Every new account is added to this protocol. */
    public static final String DEFAULT_PROTOCOL="HTTP";
    private final JdbcTemplate jdbcTemplate;


    public UserDAO(JdbcTemplate jdbcTemplate)
    {
        this.jdbcTemplate=jdbcTemplate;
    }


    public User findByUsername(String username) 
    {
        List<User> users=jdbcTemplate.query(SELECT_USER+" where u.username = ? group by u.user_id",USER_MAPPER,username);
        return users.isEmpty() ? null:users.get(0);
    }

    private static boolean isId(String id) {
        return id != null && id.matches("\\d{1,18}");
    }

    public User findById(String userId) {
        if (!isId(userId)) return null;
        List<User> users = jdbcTemplate.query(SELECT_USER + " where u.user_id = ? group by u.user_id", USER_MAPPER, userId);
        return users.isEmpty() ? null : users.get(0);
    }


    public List<UserRow> findAllRows() {
        return jdbcTemplate.query(
                "select u.user_id, u.username, group_concat(r.name order by r.name separator ', ') as role, "
                        + "u.enabled, u.created_at from users u" + ROLE_JOIN + " group by u.user_id order by u.username",
                (rs, rowNum) -> {
                    Timestamp created = rs.getTimestamp("created_at");
                    return new UserRow(rs.getString("user_id"), rs.getString("username"), rs.getString("role"),
                            !rs.getBoolean("enabled"), created == null ? null : created.toLocalDateTime());
                });
    }

    public void setEnabled(String userId, boolean enabled) {
        jdbcTemplate.update("update users set enabled = ? where user_id = ?", enabled, userId);
    }

    @Transactional
    public void updateProfile(String userId, String username, Set<String> roles) {
        jdbcTemplate.update("update users set username = ? where user_id = ?", username, userId);
        jdbcTemplate.update("delete from user_roles where user_id = ?", userId);
        roles.forEach(role -> addRole(userId, role));
    }

    private void addRole(String userId, String role) {
        jdbcTemplate.update("insert into user_roles (user_id, role_id) select ?, role_id from roles where name = ?",
                userId, role);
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
        if (!isId(userId)) return false;
        Integer count = jdbcTemplate.queryForObject(
                "select count(*) from users where user_id = ?", Integer.class, userId);
        return count != null && count > 0;
    }



    /** Saves the account and adds it to the HTTP protocol, both or neither. Returns the new id. */
    @Transactional
    public String save(User user) {
        KeyHolder keys = new GeneratedKeyHolder();
        jdbcTemplate.update(con -> {
            PreparedStatement ps = con.prepareStatement(
                    "insert into users (username, password_hash, in_path, out_path, "
                            + "min_size, max_size, allowed_extensions, blocked_extensions) "
                            + "values (?, ?, ?, ?, ?, ?, ?, ?)",
                    Statement.RETURN_GENERATED_KEYS);
            ps.setString(1, user.getUsername());
            ps.setString(2, user.getPassword());
            ps.setString(3, user.getInPath());
            ps.setString(4, user.getOutPath());
            ps.setLong(5, user.getMinSize());
            ps.setLong(6, user.getMaxSize());
            ps.setString(7, user.getAllowedExtensions());
            ps.setString(8, user.getBlockedExtensions());
            return ps;
        }, keys);
        String userId = String.valueOf(keys.getKey().longValue());
        user.getRoles().forEach(role -> addRole(userId, role));
        addProtocol(userId, DEFAULT_PROTOCOL);
        return userId;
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
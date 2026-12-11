package com.example.my_drive.service;

import com.example.my_drive.dao.UserDAO;
import com.example.my_drive.model.User;
import com.example.my_drive.model.UserOption;
import com.example.my_drive.model.UserRow;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.core.session.SessionInformation;
import org.springframework.security.core.session.SessionRegistry;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import com.example.my_drive.model.Role;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Locale;
import java.util.UUID;


@Service
public class UserService implements UserDetailsService {

    private static final String USERNAME_REGEX ="^[A-Za-z0-9._-]{3,30}$";
    private static final String USERNAME_ERROR ="Username must be 3-30 characters: letters, numbers, dots, underscores or hyphens.";
    private static final int MIN_PASSWORD_LENGTH =10;
    private static final int MAX_PASSWORD_BYTES =72; 
    private final UserDAO userDAO;
    private final PasswordEncoder passwordEncoder;
    private final FileService fileService;
    private final SessionRegistry sessionRegistry;

    public UserService(UserDAO userDAO, PasswordEncoder passwordEncoder,
                       FileService fileService, SessionRegistry sessionRegistry) {
        this.userDAO=userDAO;
        this.passwordEncoder=passwordEncoder;
        this.fileService=fileService;
        this.sessionRegistry=sessionRegistry;
    }

    public String register(String username,String password,String confirmPassword) 
    {
        return createAccount(username,password,confirmPassword,Role.USER);

    }

    public String createAccountAsAdmin(String username,String password,String confirmPassword,String roleName) 
    {
        Role role=Role.fromString(roleName);
        if(role==null) 
        {
            return "Choose a valid role";
        }
        return createAccount(username,password,confirmPassword,role);
    }

    private String createAccount(String username,String password,String confirmPassword,Role role)
     {
        String name=normalize(username);
        if(!name.matches(USERNAME_REGEX)) 
            {
            return USERNAME_ERROR;
        }
                if (!FileService.isSafeUsername(name))
            return "That username can't be used. Choose another.";
        
        String passwordError=validatePassword(name,password,confirmPassword);
        if(passwordError!=null)
             {
            return passwordError;
        }
        if(userDAO.findByUsername(name)!= null) 
        {
            return "That username is already taken.";
        }
        

        try {
            String[] dirs=fileService.accountPaths(name);     // full paths of in and out
            userDAO.save(new User(UUID.randomUUID().toString(),name,passwordEncoder.encode(password),role,dirs[0],dirs[1]));
            fileService.ensureUserFolders(name,role);          // in and out; auto for admins only
            return null;
        } 
        catch (DataIntegrityViolationException duplicate) 
        {
           return "That username is already taken.";
        }
    }


    private String validatePassword(String name,String password,String confirmPassword) 
    {
        if(password.length()<MIN_PASSWORD_LENGTH)
             {
            return "Password must be at least "+MIN_PASSWORD_LENGTH + " characters.";
        }
        if(password.getBytes(StandardCharsets.UTF_8).length>MAX_PASSWORD_BYTES) 
            {
            return "Password is too long (maximum " +MAX_PASSWORD_BYTES+ " bytes).";
        }
        if(!password.matches(".*[a-z].*") || !password.matches(".*[A-Z].*")|| !password.matches(".*[0-9].*") || !password.matches(".*[^A-Za-z0-9].*")) {
            return "Password needs a lowercase letter, an uppercase letter, a number and a symbol.";
        }
        if(password.toLowerCase(Locale.ROOT).contains(name)) 
            return "Password must not contain your username.";
        
        if (!password.equals(confirmPassword)) 
            return "Passwords do not match.";
        
        return null;
    }


    @Override
    public UserDetails loadUserByUsername(String username) {
        User user=userDAO.findByUsername(normalize(username));
        if(user==null) 
            {
            throw new UsernameNotFoundException("Unknown user");
        }
        return org.springframework.security.core.userdetails.User
                .withUsername(user.getUsername()).password(user.getPassword()).roles(user.getRole().name())
                .accountLocked(!user.isEnabled()).build();
    }


    private static String normalize(String username) {
        return username == null ? "" : username.trim().toLowerCase(Locale.ROOT);
    }

    public User findByUsername(String username)
    {
        return userDAO.findByUsername(normalize(username));
    }

        public List<UserOption> otherUsers(String userId) {
        return userDAO.findOptions(userId);
    }

    public boolean exists(String userId) {
        return userDAO.exists(userId);
    }

    public User findById(String userId) {
        return userDAO.findById(userId);
    }

    /** An admin sets a new password for another account. Returns an error message, or null on success. */
    public String resetPassword(String adminUserId, String targetUserId, String newPassword, String confirmPassword) {
        if (targetUserId.equals(adminUserId))
            return "Use Profile management to change your own password.";

        User target = userDAO.findById(targetUserId);
        if (target == null)
            return "Choose a person.";

        String error = validatePassword(target.getUsername(), newPassword, confirmPassword);
        if (error != null)
            return error;

        userDAO.updatePassword(target.getUserId(), passwordEncoder.encode(newPassword));
        return null;
    }

    /* ------------------------------------------------ admin: manage accounts */

    public List<UserRow> listUsers(String currentUserId) {
        List<UserRow> rows = userDAO.findAllRows();
        for (UserRow row : rows) {
            row.setCreatedText(FileService.whenText(row.getCreatedAt()));
            row.setSelf(row.getId().equals(currentUserId));
        }
        return rows;
    }

    /** Lock or unlock another account. Returns an error message, or null on success. */
    public String setLocked(String adminUserId, String targetUserId, boolean locked) {
        if (targetUserId.equals(adminUserId))
            return "You can't lock or unlock your own account.";
        User target = userDAO.findById(targetUserId);
        if (target == null)
            return "That account no longer exists.";

        userDAO.setEnabled(targetUserId, !locked);
        if (locked)
            endSessions(target.getUsername());      // they are signed out straight away
        return null;
    }

    /** Change another account's username and role. Returns an error message, or null on success. */
    public String updateAccount(String adminUserId, String targetUserId, String username, String roleName) {
        if (targetUserId.equals(adminUserId))
            return "You can't edit your own account here.";
        User target = userDAO.findById(targetUserId);
        if (target == null)
            return "That account no longer exists.";

        String name = normalize(username);
        if (!name.matches(USERNAME_REGEX))
            return USERNAME_ERROR;
        Role role = Role.fromString(roleName);
        if (role == null)
            return "Choose a valid role";
        if (name.equals(target.getUsername()) && role == target.getRole())
            return null;                            // nothing changed

                boolean renamed = false;
        if (!name.equals(target.getUsername())) {
            User clash = userDAO.findByUsername(name);
            if (clash != null && !clash.getUserId().equals(targetUserId))
                return "That username is already taken.";
            String storageError = fileService.renameUserStorage(targetUserId, target.getUsername(), name);
            if (storageError != null) return storageError;
            renamed = true;
        }
        try {
            userDAO.updateProfile(targetUserId, name, role.name());
        } catch (DataIntegrityViolationException duplicate) {
            if (renamed) fileService.renameUserStorage(targetUserId, name, target.getUsername());
            return "That username is already taken.";
        }
        fileService.syncUserFolders(targetUserId);  // new paths, and auto added or removed for the new role
        endSessions(target.getUsername());          // they sign in again with the new details
        return null;
    }

    /** Delete another account with all its files and shares. Returns an error message, or null on success. */
    public String deleteUser(String adminUserId, String targetUserId) {
        if (targetUserId.equals(adminUserId))
            return "You can't delete your own account.";
        User target = userDAO.findById(targetUserId);
        if (target == null)
            return "That account no longer exists.";

        endSessions(target.getUsername());
        userDAO.delete(targetUserId);               // file and share rows go with it (ON DELETE CASCADE)
                fileService.deleteUserStorage(targetUserId, target.getUsername());
        return null;
    }

    /** Signs a person out everywhere: their next request is sent to the login page. */
    private void endSessions(String username) {
        for (Object principal : sessionRegistry.getAllPrincipals()) {
            if (principal instanceof UserDetails details && details.getUsername().equals(username)) {
                sessionRegistry.getAllSessions(principal, false).forEach(SessionInformation::expireNow);
            }
        }
    }

    public String changePassword(String username,String currentPassword,String newPassword,String confirmNewPassword) {
        User user=userDAO.findByUsername(normalize(username));
        if (user==null) 
            return "Account not found.";

        if(currentPassword.getBytes(StandardCharsets.UTF_8).length>MAX_PASSWORD_BYTES || !passwordEncoder.matches(currentPassword,user.getPassword())) 
        {
            return "Current password is incorrect.";
        }

        if(newPassword.equals(currentPassword)) 
            return "New password must be different from your current password.";
        
        String error=validatePassword(user.getUsername(),newPassword,confirmNewPassword);
        if(error!=null) 
            return error;

        userDAO.updatePassword(user.getUserId(),passwordEncoder.encode(newPassword));
        return null;
    }
}
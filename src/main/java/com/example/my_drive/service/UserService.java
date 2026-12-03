package com.example.my_drive.service;

import com.example.my_drive.dao.UserDAO;
import com.example.my_drive.model.User;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import com.example.my_drive.model.Role;
import java.util.List;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.UUID;


@Service
public class UserService implements UserDetailsService {

    private static final String USERNAME_REGEX ="^[A-Za-z0-9._-]{3,30}$";
    private static final int MIN_PASSWORD_LENGTH =10;
    private static final int MAX_PASSWORD_BYTES =72; 
    private static final int MAX_EMAIL_LENGTH = 254;
    private static final String EMAIL_REGEX ="^[A-Za-z0-9._%+-]{1,64}@[A-Za-z0-9](?:[A-Za-z0-9-]{0,61}[A-Za-z0-9])?(?:\\.[A-Za-z0-9](?:[A-Za-z0-9-]{0,61}[A-Za-z0-9])?)*\\.[A-Za-z]{2,}$";
    private final UserDAO userDAO;
    private final PasswordEncoder passwordEncoder;

    public UserService(UserDAO userDAO,PasswordEncoder passwordEncoder) {
        this.userDAO=userDAO;
        this.passwordEncoder=passwordEncoder;
    }

    public String register(String username,String email,String password,String confirmPassword) 
    {
        return createAccount(username,email,password,confirmPassword,Role.USER);

    }

    public String createAccountAsAdmin(String username,String email,String password,String confirmPassword,String roleName) 
    {
        Role role=Role.fromString(roleName);
        if(role==null) 
        {
            return "Choose a valid role";
        }
        return createAccount(username,email,password,confirmPassword,role);
    }

    private String createAccount(String username,String email,String password,String confirmPassword,Role role)
     {
        String name=normalize(username);
        String mail=normalize(email);
        if(!name.matches(USERNAME_REGEX)) 
            {
            return "Username must be 3-30 characters: letters, numbers, dots, underscores or hyphens.";
        }
        if (mail.length() > MAX_EMAIL_LENGTH || !mail.matches(EMAIL_REGEX)) {
            return "Enter a valid email address.";
        }
        String passwordError=validatePassword(name,password,confirmPassword);
        if(passwordError!=null)
             {
            return passwordError;
        }
        if(userDAO.findByUsername(name)!= null) 
        {
            return "That username is already taken.";
        }
        if (userDAO.findByEmail(mail)!=null) 
            return "That email address is already registered.";
        

        try {
            userDAO.save(new User(UUID.randomUUID().toString(),name,mail,passwordEncoder.encode(password),role));
            return null;
        } 
        catch (DataIntegrityViolationException duplicate) 
        {
           return userDAO.findByEmail(mail)!=null? "That email address is already registered.": "That username is already taken.";
        }
    }


    public List<User> listUsers()
    {
        return userDAO.findAll();
    }

    public String changeRole(String adminUsername,String targetUserId,String roleName) 
    {
        Role role=Role.fromString(roleName);
        if(role==null) {
            return "Choose a valid role.";
        }
        User target=userDAO.findById(targetUserId);
        if (target==null)
        {
            return "Account not found.";
        }
        if(target.getUsername().equals(normalize(adminUsername)))
        {
            return "You cannot change your own role.";
        }
        userDAO.updateRole(target.getUserId(),role);
        return null;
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
                .withUsername(user.getUsername()).password(user.getPassword()).roles(user.getRole().name()).build();
    }


    private static String normalize(String username) {
        return username == null ? "" : username.trim().toLowerCase(Locale.ROOT);
    }

    public User findByUsername(String username)
    {
        return userDAO.findByUsername(normalize(username));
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
package com.example.my_drive.service;

import com.example.my_drive.dao.RoleDAO;
import com.example.my_drive.dao.UserDAO;
import com.example.my_drive.model.User;
import com.example.my_drive.model.UserOption;
import com.example.my_drive.model.UserRow;
import com.example.my_drive.model.UserSettingsForm;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.core.session.SessionInformation;
import org.springframework.security.core.session.SessionRegistry;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import com.example.my_drive.model.Role;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;


@Service
public class UserService implements UserDetailsService {

    private static final String USERNAME_REGEX ="^[A-Za-z0-9._-]{3,30}$";
    private static final String USERNAME_ERROR ="Username must be 3-30 characters: letters, numbers, dots, underscores or hyphens.";
    private static final int MIN_PASSWORD_LENGTH =10;
    private static final int MAX_PASSWORD_BYTES =72; 
    private static final Pattern EXTENSION = Pattern.compile("[a-z0-9]{1,15}");
    private static final Pattern SIZE_NUMBER = Pattern.compile("\\d{1,15}(\\.\\d{1,6})?");
    private static final String HTTP = "HTTP";
    private static final Pattern NAME_RULE = Pattern.compile("[a-z0-9._\\-*?]{1,100}");


    private final UserDAO userDAO;
    private final RoleDAO roleDAO;
    private final PasswordEncoder passwordEncoder;
    private final FileService fileService;
    private final SessionRegistry sessionRegistry;

    public UserService(UserDAO userDAO, RoleDAO roleDAO, PasswordEncoder passwordEncoder,
                       FileService fileService, SessionRegistry sessionRegistry) {
        this.userDAO=userDAO;
        this.roleDAO=roleDAO;
        this.passwordEncoder=passwordEncoder;
        this.fileService=fileService;
        this.sessionRegistry=sessionRegistry;
    }



    public String createAccountAsAdmin(String username,String password,String confirmPassword,List<String> roleNames)
    {
        Set<String> roles=validRoles(roleNames);
        if(roles==null)
        {
            return "Choose at least one valid role";
        }
        return createAccount(username,password,confirmPassword,roles);
    }

    /** The chosen role names, or null if none were chosen or one is not in the roles table. */
    private Set<String> validRoles(List<String> names) {
        if (names == null || names.isEmpty()) return null;
        Set<String> result = new LinkedHashSet<>(names);
        return result.stream().allMatch(name -> roleDAO.findByName(name) != null) ? result : null;
    }

    private String createAccount(String username,String password,String confirmPassword,Set<String> roles)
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
            userDAO.save(new User(null, name, passwordEncoder.encode(password),
                    roles, dirs[0], dirs[1]));
            fileService.ensureUserFolders(name,roles.stream().anyMatch(Role::isAdminRole));   // in and out; auto for admins only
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
        boolean httpAllowed = userDAO.findProtocols(user.getUserId()).contains(HTTP);
        return org.springframework.security.core.userdetails.User
                .withUsername(user.getUsername()).password(user.getPassword()).authorities(authoritiesOf(user))
                .accountLocked(!user.isEnabled())
                .disabled(!httpAllowed)               // no HTTP = cannot sign in to the website
                .build();
    }


    /** ROLE_<name> for each role, plus ADMIN_ACCESS for admin roles. */
    private static String[] authoritiesOf(User user) {
        List<String> authorities = new ArrayList<>();
        user.getRoles().forEach(role -> authorities.add("ROLE_" + role));
        if (user.isAdmin()) authorities.add(Role.ADMIN_ACCESS);
        return authorities.toArray(String[]::new);
    }

    public List<Role> roles() {
        return roleDAO.findAll();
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

    /** Change an account's username and roles. Returns an error message, or null on success. */
    private String updateAccount(String targetUserId, String username, List<String> roleNames) {
        User target = userDAO.findById(targetUserId);
        if (target == null)
            return "That account no longer exists.";

        String name = normalize(username);
        if (!name.matches(USERNAME_REGEX))
            return USERNAME_ERROR;
        Set<String> roles = validRoles(roleNames);
        if (roles == null)
            return "Choose at least one valid role";
        if (name.equals(target.getUsername()) && target.getRoles().equals(roles))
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
            userDAO.updateProfile(targetUserId, name, roles);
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


public UserSettingsForm settingsFor(User user) {
    return UserSettingsForm.of(user, userDAO.findProtocols(user.getUserId()));
}

/** Saves username, role, protocols, extensions and size limits. Returns an error message, or null on success. */
public String updateAccountSettings(String adminUserId, String targetUserId, UserSettingsForm form) {
    User target = userDAO.findById(targetUserId);
    if (target == null)
        return "That account no longer exists.";

    List<String> protocols;
    List<String> allowed;
    List<String> blocked;
    long min;
    long max;
    try {                                           // check everything before anything is saved
        protocols = cleanProtocols(form.getProtocols());
        allowed = cleanExtensions(form.getAllowedExtensions());
        blocked = cleanExtensions(form.getBlockedExtensions());
        for (String ext : allowed) {
            if (blocked.contains(ext))
                throw new IllegalArgumentException("." + ext + " can't be both allowed and blocked.");
        }
        min = parseSize(form.getMinValue(), form.getMinUnit(), "minimum");
        max = parseSize(form.getMaxValue(), form.getMaxUnit(), "maximum");
        if (max == 0)
            throw new IllegalArgumentException("The maximum file size must be more than zero.");
        if (min > max)
            throw new IllegalArgumentException("The minimum file size can't be bigger than the maximum.");
        if (String.join(",", allowed).length() > 1000 || String.join(",", blocked).length() > 1000)
            throw new IllegalArgumentException("Too many extensions in one list.");
    } catch (IllegalArgumentException invalid) {
        return invalid.getMessage();
    }

    if (targetUserId.equals(adminUserId)) {
        form.setRoles(new ArrayList<>(target.getRoles()));   // your own roles are fixed, whatever was sent
        if (!protocols.contains(HTTP))
            return "You can't turn off HTTP for your own account.";
    }

    String error = updateAccount(targetUserId, form.getUsername(), form.getRoles());
    if (error != null)
        return error;

    List<String> before = userDAO.findProtocols(targetUserId);
    userDAO.saveSettings(targetUserId, protocols, min, max, String.join(",", allowed), String.join(",", blocked));
    if (before.contains(HTTP) && !protocols.contains(HTTP))
        endSessions(target.getUsername());        // signed out straight away
    return null;
}

private static List<String> cleanProtocols(List<String> chosen) {
    List<String> result = new ArrayList<>();
    if (chosen != null) {
        for (String p : chosen) {
            String name = p == null ? "" : p.trim().toUpperCase(Locale.ROOT);
            if (!UserSettingsForm.PROTOCOLS.contains(name))
                throw new IllegalArgumentException("Unknown protocol.");
            if (!result.contains(name))
                result.add(name);
        }
    }
    if (result.isEmpty())
        throw new IllegalArgumentException("Allow at least one protocol.");
    return result;
}

/** "PDF, .docx *.png" becomes [pdf, docx, png]. */
private static List<String> cleanExtensions(String raw) {
    LinkedHashSet<String> result = new LinkedHashSet<>();
    for (String part : (raw == null ? "" : raw).split("[,;\\s]+")) {
        String rule = part.trim().toLowerCase(Locale.ROOT);
        if (rule.isEmpty())
            continue;
        String bare = rule.replaceFirst("^\\*?\\.?", "");
        if (EXTENSION.matcher(bare).matches()) {
            rule = bare;                                   // pdf, .pdf and *.pdf all mean "pdf"
        } else if (NAME_RULE.matcher(rule).matches() && rule.matches(".*[a-z0-9].*")) {
            rule = rule.replaceAll("\\*{2,}", "*");        // a pattern such as a*.pdf
        } else {
            throw new IllegalArgumentException("\"" + (part.length() > 20 ? part.substring(0, 20) + "…" : part)
                    + "\" is not a valid rule. Use letters, numbers, * and ?, like pdf or a*.pdf.");
        }
        result.add(rule);
    }
    if (result.size() > 100)
        throw new IllegalArgumentException("Too many extensions in one list.");
    return new ArrayList<>(result);
}
    private static long parseSize(String value, String unit, String label) {
        long factor = switch (unit == null ? "" : unit.trim().toUpperCase(Locale.ROOT)) {
            case "B" -> 1L;
            case "KB" -> 1024L;
            case "MB" -> 1024L * 1024;
            case "GB" -> 1024L * 1024 * 1024;
            default -> throw new IllegalArgumentException("Choose a unit for the " + label + " file size.");
        };
        String number = value == null ? "" : value.trim().replace(',', '.');
        if (!SIZE_NUMBER.matcher(number).matches())
            throw new IllegalArgumentException("Enter the " + label + " file size as a positive number.");
        try {
            return new BigDecimal(number).multiply(BigDecimal.valueOf(factor))
                    .setScale(0, RoundingMode.HALF_UP).longValueExact();
        } catch (ArithmeticException tooBig) {
            throw new IllegalArgumentException("The " + label + " file size is too large.");
        }
    }
}
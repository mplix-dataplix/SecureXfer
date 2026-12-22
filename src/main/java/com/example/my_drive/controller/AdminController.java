package com.example.my_drive.controller;

import com.example.my_drive.model.Role;
import com.example.my_drive.model.User;
import com.example.my_drive.model.UserSettingsForm;
import com.example.my_drive.service.UserService;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.util.List;
import java.util.Set;

@Controller
@RequestMapping("/{area}")
public class AdminController {

    private final UserService userService;

    public AdminController(UserService userService) {
        this.userService = userService;
    }

    /*
     * Who may use which page is decided in SecurityConfig, by permission:
     *   /{area}/accounts/reset-password  RESET_PASSWORDS
     *   /{area}/accounts/**              MANAGE_USERS
     */

    /** The role checkboxes are filled from the roles table. */
    @ModelAttribute("roleOptions")
    public List<Role> roleOptions() {
        return userService.roles();
    }

    /** Of those, the roles this admin is allowed to give out. */
    @ModelAttribute("assignable")
    public Set<String> assignable(Authentication authentication) {
        return userService.assignableRoleNames(currentUserId(authentication));
    }

    /* ------------------------------------------------ Accounts > Add user */

    @GetMapping("/accounts")
    public String accounts() {
        return "admin-accounts";
    }

    @PostMapping("/accounts")
    public String createUser(Authentication authentication,
                             @RequestParam(defaultValue = "") String username,
                             @RequestParam(defaultValue = "") String password,
                             @RequestParam(defaultValue = "") String confirmPassword,
                             @RequestParam(required = false) List<String> roles,
                             Model model, RedirectAttributes redirect) {
        String error = userService.createAccountAsAdmin(currentUserId(authentication), username, password, confirmPassword, roles);
        if (error != null) {
            model.addAttribute("error", error);
            model.addAttribute("formUsername", username);
            model.addAttribute("formRoles", roles == null ? List.of() : roles);
            return "admin-accounts";
        }
        redirect.addFlashAttribute("notice", "Account created.");
        return "redirect:" + Area.base() + "/accounts";
    }

    /* ------------------------------------------ Accounts > Reset password */

    @GetMapping("/accounts/reset-password")
    public String resetPasswordPage(Authentication authentication, Model model) {
        model.addAttribute("users", userService.otherUsers(currentUserId(authentication)));
        return "admin-reset-password";
    }

    @PostMapping("/accounts/reset-password")
    public String resetPassword(Authentication authentication,
                                @RequestParam(defaultValue = "") String userId,
                                @RequestParam(defaultValue = "") String password,
                                @RequestParam(defaultValue = "") String confirmPassword,
                                Model model, RedirectAttributes redirect) {
        String adminId = currentUserId(authentication);
        String error = userService.resetPassword(adminId, userId, password, confirmPassword);
        if (error != null) {
            model.addAttribute("error", error);
            model.addAttribute("formUserId", userId);
            model.addAttribute("users", userService.otherUsers(adminId));
            return "admin-reset-password";
        }
        User target = userService.findById(userId);
        redirect.addFlashAttribute("notice", "Password reset for " + target.getUsername() + ".");
        return "redirect:" + Area.base() + "/accounts/reset-password";
    }

    /* -------------------------------------------- Accounts > Display users */

    @GetMapping("/accounts/users")
    public String users(Authentication authentication, Model model) {
        model.addAttribute("users", userService.listUsers(currentUserId(authentication)));
        return "admin-users";
    }

    @PostMapping("/accounts/users/{id}/lock")
    public String lock(Authentication authentication, @PathVariable String id, RedirectAttributes redirect) {
        return setLocked(authentication, id, true, redirect);
    }

    @PostMapping("/accounts/users/{id}/unlock")
    public String unlock(Authentication authentication, @PathVariable String id, RedirectAttributes redirect) {
        return setLocked(authentication, id, false, redirect);
    }

    @PostMapping("/accounts/users/{id}/delete")
    public String delete(Authentication authentication, @PathVariable String id, RedirectAttributes redirect) {
        User target = userService.findById(id);
        String error = userService.deleteUser(currentUserId(authentication), id);
        return backToUsers(redirect, error, "Deleted " + (target == null ? "account" : target.getUsername()) + ".");
    }

    /** Admins can edit any account, including their own. */
    @GetMapping("/accounts/users/{id}/edit")
    public String editPage(Authentication authentication, @PathVariable String id, Model model, RedirectAttributes redirect) {
        User target = userService.findById(id);
        if (target == null) {
            return backToUsers(redirect, "That account no longer exists.", null);
        }
        if (!userService.canManage(currentUserId(authentication), id)) {
            return backToUsers(redirect, "You can't manage an account that has more access than your own.", null);
        }
        showEditForm(model, target, userService.settingsFor(target), null);
        return "admin-user-edit";
    }

    @PostMapping("/accounts/users/{id}/edit")
    public String edit(Authentication authentication, @PathVariable String id,
                    @ModelAttribute("form") UserSettingsForm form,
                    Model model, RedirectAttributes redirect) {
        String error = userService.updateAccountSettings(currentUserId(authentication), id, form);
        if (error == null) {
            return backToUsers(redirect, null, "Account updated.");
        }
        User target = userService.findById(id);
        if (target == null) {
            return backToUsers(redirect, error, null);
        }
        showEditForm(model, target, form, error);
        return "admin-user-edit";
    }

    private static void showEditForm(Model model, User target, UserSettingsForm form, String error) {
        model.addAttribute("target", target);
        model.addAttribute("form", form);
        model.addAttribute("protocolOptions", UserSettingsForm.PROTOCOLS);
        if (error != null) model.addAttribute("error", error);
    }
   

    private String setLocked(Authentication authentication, String id, boolean locked, RedirectAttributes redirect) {
        User target = userService.findById(id);
        String error = userService.setLocked(currentUserId(authentication), id, locked);
        String name = target == null ? "account" : target.getUsername();
        return backToUsers(redirect, error, (locked ? "Locked " : "Unlocked ") + name + ".");
    }

    private static String backToUsers(RedirectAttributes redirect, String error, String notice) {
        redirect.addFlashAttribute(error != null ? "error" : "notice", error != null ? error : notice);
        return "redirect:" + Area.base() + "/accounts/users";
    }



    private String currentUserId(Authentication authentication) {
        return userService.findByUsername(authentication.getName()).getUserId();
    }
}
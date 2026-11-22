package com.docuMind.backend.controller;

import java.time.Instant;
import java.util.List;

import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.docuMind.backend.model.User;
import com.docuMind.backend.model.enums.UserRole;
import com.docuMind.backend.repository.TenantRepository;
import com.docuMind.backend.services.UserService;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

// The caller's own account ("Mon compte"), and the list of every account for the SUPER_ADMIN.
@RestController
@RequestMapping("/api/v1/users")
public class UserController {

    private final UserService userService;
    private final TenantRepository tenantRepository;

    public UserController(UserService userService, TenantRepository tenantRepository) {
        this.userService = userService;
        this.tenantRepository = tenantRepository;
    }

    // GET /api/v1/users: every account of the platform, by name (SUPER_ADMIN)
    @PreAuthorize("hasRole('SUPER_ADMIN')")
    @GetMapping
    public List<Account> all() {
        return userService.getAllUsers().stream().map(this::account).toList();
    }

    // GET /api/v1/users/me: the caller's own account
    @GetMapping("/me")
    public ResponseEntity<Account> me(Authentication caller) {
        return ResponseEntity.ok(account(userService.getUserByEmail(caller.getName())));
    }

    // POST /api/v1/users/me/password {currentPassword, newPassword}: they change their own password.
    // 400 when the current one is wrong or the new one too short
    @PostMapping("/me/password")
    public ResponseEntity<Account> changeMyPassword(@Valid @RequestBody PasswordChange change, Authentication caller) {
        userService.changeOwnPassword(caller.getName(), change.currentPassword(), change.newPassword());
        return ResponseEntity.ok(account(userService.getUserByEmail(caller.getName())));
    }

    // POST /api/v1/users/me/first-password {newPassword}: the password a student chooses after
    // signing in with a login link. Then the web app refreshes its session (the new access token no
    // longer says a password is due). 400 when none is due
    @PostMapping("/me/first-password")
    public ResponseEntity<Account> setFirstPassword(@Valid @RequestBody FirstPassword body, Authentication caller) {
        userService.setFirstPassword(caller.getName(), body.newPassword());
        return ResponseEntity.ok(account(userService.getUserByEmail(caller.getName())));
    }

    public record FirstPassword(
        @NotBlank(message = "Le mot de passe est obligatoire.")
        @Size(min = 8, max = 100, message = "Le mot de passe doit faire au moins 8 caractères.")
        String newPassword)
    {
        @Override
        public String toString() { return "FirstPassword[****]"; }
    }

    public record PasswordChange(
        @NotBlank(message = "Le mot de passe actuel est obligatoire.")
        String currentPassword,
        @NotBlank(message = "Le nouveau mot de passe est obligatoire.")
        @Size(min = 8, max = 100, message = "Le nouveau mot de passe doit faire au moins 8 caractères.")
        String newPassword)
    {
        @Override
        public String toString() { return "PasswordChange[****]"; }
    }

    // formation: the name of the account's formation, null for SUPER_ADMIN.
    // passwordSetBySelf: they chose their password (false: an owner or the admin set it)
    public record Account(String id, String name, String firstName, String lastName, String email, UserRole role,
                          String formation, Boolean passwordSetBySelf, Instant passwordSetAt) {}

    private Account account(User user) {
        String formation = user.getTenantId() == null ? null
            : tenantRepository.findById(user.getTenantId()).map(t -> t.getName()).orElse(null);
        return new Account(user.getId(), user.getName(), user.getFirstName(), user.getLastName(), user.getEmail(),
            user.getRole(), formation,
            user.getPasswordSetBy() == null ? null : user.getPasswordSetBy().equals(user.getEmail()),
            user.getPasswordSetAt());
    }
}

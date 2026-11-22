package com.docuMind.backend.services;

import java.time.Instant;
import java.util.List;

import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.docuMind.backend.exception.ConflictException;
import com.docuMind.backend.exception.UserNotFoundException;
import com.docuMind.backend.model.User;
import com.docuMind.backend.model.enums.UserRole;
import com.docuMind.backend.repository.UserRepository;

// Accounts: creating them (with a hashed password), passwords, lookups. Who may create which
// account is decided by the callers (FormationService, MemberService, AuthController).
@Service
public class UserService {

    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;

    public UserService(UserRepository userRepository, PasswordEncoder passwordEncoder) {
        this.userRepository = userRepository;
        this.passwordEncoder = passwordEncoder;
    }

    // A new account. tenantId: its formation (null only for SUPER_ADMIN). setBy: the e-mail of who
    // chose the password (the owner or admin creating the account). 409 when the e-mail is taken.
    @Transactional
    public User createAccount(String firstName, String lastName, String email, String password,
                              UserRole role, String tenantId, String setBy) {
        String address = email.strip().toLowerCase();
        if (userRepository.findByEmail(address).isPresent())
            throw new ConflictException("Un compte existe déjà avec l'e-mail " + address + ".");
        User user = new User(null, address, null, role);
        user.setNames(firstName.strip(), lastName.strip());
        user.setTenantId(tenantId);
        user.setPassword(passwordEncoder.encode(password), setBy, Instant.now());
        return userRepository.save(user);
    }

    // a new password for this account, set by `by` (the user, or the owner who resets it)
    @Transactional
    public void setPassword(User user, String password, String by) {
        user.setPassword(passwordEncoder.encode(password), by, Instant.now());
        userRepository.save(user);
    }

    // "Changer mon mot de passe": the current one is asked, so a phone left unlocked isn't enough
    @Transactional
    public void changeOwnPassword(String email, String currentPassword, String newPassword) {
        User user = getUserByEmail(email);
        if (currentPassword == null || !passwordEncoder.matches(currentPassword, user.getPassword()))
            throw new IllegalArgumentException("Le mot de passe actuel n'est pas le bon.");
        if (passwordEncoder.matches(newPassword, user.getPassword()))
            throw new IllegalArgumentException("Le nouveau mot de passe doit être différent de l'actuel.");
        user.setMustChangePassword(false);
        setPassword(user, newPassword, email);
    }

    // after a login link: the student chooses a password (no current one to give); the flag is cleared.
    // 400 when no password is due
    @Transactional
    public void setFirstPassword(String email, String newPassword) {
        User user = getUserByEmail(email);
        if (!user.isMustChangePassword())
            throw new IllegalArgumentException("Utilisez « Changer mon mot de passe ».");
        user.setMustChangePassword(false);
        setPassword(user, newPassword, email);
    }

    public User getUserByEmail(String email) {
        return userRepository.findByEmail(email)
                .orElseThrow(() -> new UserNotFoundException("User not found with email: " + email));
    }

    public User getUserById(String id) {
        return userRepository.findById(id)
                .orElseThrow(() -> new UserNotFoundException("User not found with id: " + id));
    }

    // every account of the platform, by name (SUPER_ADMIN)
    public List<User> getAllUsers() {
        return userRepository.findAllByOrderByNameAsc();
    }
}

package com.docuMind.backend.model;

import java.time.Instant;
import java.util.Collection;
import java.util.List;

import jakarta.persistence.*;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.userdetails.UserDetails;
import com.docuMind.backend.model.enums.UserRole;

@Entity
@Table(name = "users", indexes = @Index(name = "idx_users_tenant", columnList = "tenant_id"))
public class User implements UserDetails {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private String id;

    @Column(nullable = false)
    private String name;

    @Column(nullable = false, unique = true)
    private String email;

    @Column(nullable = false)
    private String password;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private UserRole role;

    // the formation (tenant) this account belongs to; null for SUPER_ADMIN only (docs/DESIGN.md §5.1).
    // Services read the caller's tenant through CurrentUser.tenantId(), not from here.
    @Column(name = "tenant_id")
    private String tenantId;

    // name is what is shown ("Prénom Nom"); the accounts an owner creates also keep the two parts
    @Column
    private String firstName;

    @Column
    private String lastName;

    // who set the current password and when: the user (their own e-mail), or the owner or admin
    // who created the account or reset it
    @Column
    private String passwordSetBy;

    @Column
    private Instant passwordSetAt;

    // signed in with a login link: they must choose a password before anything else
    // (PasswordChangeInterceptor refuses every other call meanwhile)
    @Column(nullable = false)
    private boolean mustChangePassword = false;

    public User() {}

    public User(String name, String email, String password, UserRole role) {
        this.name = name;
        this.email = email;
        this.password = password;
        this.role = role;
    }

    @Override
    public Collection<? extends GrantedAuthority> getAuthorities() {
        return List.of(new SimpleGrantedAuthority("ROLE_" + this.role.name()));
    }

    @Override public String getUsername()              { return this.email; }
    @Override public boolean isAccountNonExpired()     { return true; }
    @Override public boolean isAccountNonLocked()      { return true; }
    @Override public boolean isCredentialsNonExpired() { return true; }
    @Override public boolean isEnabled()               { return true; }

    public String getId()       { return id; }
    public void setId(String id){ this.id = id; }
    public String getName()     { return name; }
    public void setName(String name) { this.name = name; }
    public String getEmail()    { return email; }
    public void setEmail(String email) { this.email = email; }
    @Override
    public String getPassword() { return password; }
    public void setPassword(String password) { this.password = password; }
    public UserRole getRole()   { return role; }
    public void setRole(UserRole role) {
        this.role = (role == null) ? UserRole.STUDENT : role;
    }
    public String getTenantId() { return tenantId; }
    public void setTenantId(String tenantId) { this.tenantId = tenantId; }
    public String getFirstName() { return firstName; }
    public String getLastName()  { return lastName; }
    public String getPasswordSetBy()  { return passwordSetBy; }
    public Instant getPasswordSetAt() { return passwordSetAt; }
    public boolean isMustChangePassword() { return mustChangePassword; }
    public void setMustChangePassword(boolean must) { this.mustChangePassword = must; }

    // "Prénom Nom", which becomes the name shown and signed
    public void setNames(String firstName, String lastName) {
        this.firstName = firstName;
        this.lastName = lastName;
        this.name = firstName + " " + lastName;
    }

    // hash: already encoded; by: the e-mail of who set it
    public void setPassword(String hash, String by, Instant at) {
        this.password = hash;
        this.passwordSetBy = by;
        this.passwordSetAt = at;
    }
}
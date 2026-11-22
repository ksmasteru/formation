package com.docuMind.backend.security;

import java.security.Principal;

import com.docuMind.backend.model.enums.UserRole;

// The authenticated caller, rebuilt from the access token's claims on every request
// (JwtAuthenticationFilter), with no database lookup. getName() is the e-mail, so
// Authentication.getName() keeps returning it. tenantId is null for SUPER_ADMIN only; services
// read it through CurrentUser. mustChangePassword: signed in with a login link and no password
// chosen yet (PasswordChangeInterceptor).
public record AuthUser(String email, String userId, String tenantId, UserRole role, boolean mustChangePassword)
        implements Principal {
    @Override
    public String getName() {
        return email;
    }
}

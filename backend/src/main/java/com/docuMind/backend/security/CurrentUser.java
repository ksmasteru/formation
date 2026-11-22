package com.docuMind.backend.security;

import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;

import com.docuMind.backend.model.enums.UserRole;

// The caller of the current request (docs/DESIGN.md §5.1). Services read the tenant ONLY through
// tenantId(), never user.getTenantId(): with one formation per account it comes from the token's
// "tid" claim, and if accounts can later belong to several formations, only this class and the
// login code change.
@Component
public class CurrentUser {

    public AuthUser get() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication != null && authentication.getPrincipal() instanceof AuthUser user)
            return user;
        throw new AccessDeniedException("Vous n'êtes pas connecté.");
    }

    public String userId() {
        return get().userId();
    }

    public String email() {
        return get().email();
    }

    public UserRole role() {
        return get().role();
    }

    // the caller's formation; 403 for an account that has none (SUPER_ADMIN)
    public String tenantId() {
        String tenantId = get().tenantId();
        if (tenantId == null)
            throw new AccessDeniedException("Ce compte n'appartient à aucune formation.");
        return tenantId;
    }
}

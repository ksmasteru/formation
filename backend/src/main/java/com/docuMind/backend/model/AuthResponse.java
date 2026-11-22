package com.docuMind.backend.model;

import com.docuMind.backend.model.enums.UserRole;

// /api/auth/login, /link and /refresh. mustChangePassword: the web app sends them to choose a
// password first (after a login link).
public record AuthResponse(String accessToken, String refreshToken, String type, UserRole Role, boolean mustChangePassword) {

    public static AuthResponse of(String accessToken, String refreshToken, User user) {
        return new AuthResponse(accessToken, refreshToken, "Bearer", user.getRole(), user.isMustChangePassword());
    }
}

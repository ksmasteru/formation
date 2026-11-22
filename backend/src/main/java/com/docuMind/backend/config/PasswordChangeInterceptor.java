package com.docuMind.backend.config;

import java.util.Set;

import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.servlet.HandlerInterceptor;

import com.docuMind.backend.security.AuthUser;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

// After a login link (docs/DESIGN.md §2.1) the student must choose a password before anything else:
// while the access token says so (claim "pwd"), every API call but these answers
// 403 {"message": "PASSWORD_CHANGE_REQUIRED"}. Registered in WebMvcConfig.
public class PasswordChangeInterceptor implements HandlerInterceptor {

    static final Set<String> ALLOWED = Set.of("/api/v1/users/me", "/api/v1/users/me/first-password");

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) throws Exception {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication == null || !(authentication.getPrincipal() instanceof AuthUser user) || !user.mustChangePassword())
            return true;
        if (ALLOWED.contains(request.getRequestURI()))
            return true;
        response.setStatus(HttpStatus.FORBIDDEN.value());
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.getWriter().write("{\"message\":\"PASSWORD_CHANGE_REQUIRED\"}");
        return false;
    }
}

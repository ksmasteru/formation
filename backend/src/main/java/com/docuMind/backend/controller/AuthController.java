package com.docuMind.backend.controller;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Map;
import java.util.Optional;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.docuMind.backend.config.RateLimiter;
import com.docuMind.backend.exception.SessionExpiredException;
import com.docuMind.backend.model.AuthResponse;
import com.docuMind.backend.model.User;
import com.docuMind.backend.model.enums.UserRole;
import com.docuMind.backend.security.JwtService;
import com.docuMind.backend.security.LoginLinkService;
import com.docuMind.backend.security.RefreshToken;
import com.docuMind.backend.security.RefreshTokenRepository;
import com.docuMind.backend.security.RefreshTokenService;
import com.docuMind.backend.services.UserService;

import jakarta.servlet.http.HttpServletRequest;

// The public auth endpoints (/api/auth/**, permitAll in SecurityConfig): sign in with a password or
// a login link, refresh the session, sign out, and the one-off creation of the SUPER_ADMIN.
// Every other account is created by someone: formations and their owner by the SUPER_ADMIN
// (FormationController), assistants and students by their owner (MemberController).
@RestController
@RequestMapping("/api/auth")
public class AuthController {

    @Value("${app.security.admin-key}")
    private String adminSecretKey;

    // login attempts per minute, counted per client address and per e-mail (password guessing)
    @Value("${app.rate-limit.login-per-minute:10}")
    private int loginPerMinute;

    private final UserService userService;
    private final AuthenticationManager authenticationManager;
    private final JwtService jwtService;
    private final RefreshTokenService refreshTokenService;
    private final RefreshTokenRepository refreshTokenRepository;
    private final LoginLinkService loginLinkService;
    private final RateLimiter rateLimiter;

    public AuthController(UserService userService, AuthenticationManager authenticationManager, JwtService jwtService,
                          RefreshTokenService refreshTokenService, RefreshTokenRepository refreshTokenRepository,
                          LoginLinkService loginLinkService, RateLimiter rateLimiter) {
        this.userService = userService;
        this.authenticationManager = authenticationManager;
        this.jwtService = jwtService;
        this.refreshTokenService = refreshTokenService;
        this.refreshTokenRepository = refreshTokenRepository;
        this.loginLinkService = loginLinkService;
        this.rateLimiter = rateLimiter;
    }

    // POST /api/auth/register-admin {admin_key, firstName, lastName, email, password}: the platform
    // owner's account (SUPER_ADMIN, no formation). Protected by ADMIN_KEY, not by a session.
    @PostMapping("/register-admin")
    public ResponseEntity<?> registerAdmin(@RequestBody Map<String, String> request) {
        String providedKey = request.get("admin_key");
        if (providedKey == null || providedKey.isEmpty())
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body(Map.of("error", "Invalid key"));
        // constant-time comparison: the time taken says nothing about how much of the key matched
        if (!MessageDigest.isEqual(adminSecretKey.getBytes(StandardCharsets.UTF_8), providedKey.getBytes(StandardCharsets.UTF_8)))
            return ResponseEntity.status(HttpStatus.FORBIDDEN).body(Map.of("error", "Unauthorized token."));
        String password = request.get("password");
        if (password == null || password.length() < 8)
            return ResponseEntity.badRequest().body(Map.of("error", "password: 8 characters minimum"));
        User admin = userService.createAccount(request.getOrDefault("firstName", "Admin"),
            request.getOrDefault("lastName", ""), request.get("email"), password, UserRole.SUPER_ADMIN, null, request.get("email"));
        return ResponseEntity.ok(Map.of("name", admin.getName(), "email", admin.getEmail(), "role", admin.getRole()));
    }

    // POST /api/auth/login {email, password}: 401 when they don't match, 429 past the rate limit
    @PostMapping("/login")
    public ResponseEntity<?> login(@RequestBody Map<String, String> request, HttpServletRequest http) {
        String email = String.valueOf(request.get("email")).strip().toLowerCase();
        rateLimiter.check("login:ip:" + http.getRemoteAddr(), loginPerMinute);
        rateLimiter.check("login:email:" + email, loginPerMinute);
        try {
            authenticationManager.authenticate(new UsernamePasswordAuthenticationToken(email, request.get("password")));
        }
        catch (BadCredentialsException e) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body(Map.of("error", "Invalid email or password"));
        }
        return ResponseEntity.ok(session(userService.getUserByEmail(email)));
    }

    // POST /api/auth/link {token}: signs a student in from a login link (POST /api/v1/members/{id}/
    // login-link makes them); token is the last part of <web app>/t/<token>. Single-use: 401 when
    // unknown, expired, already used or replaced. The student must then choose a password.
    @PostMapping("/link")
    public ResponseEntity<?> loginWithLink(@RequestBody Map<String, String> request) {
        return ResponseEntity.ok(session(loginLinkService.signIn(request.get("token"))));
    }

    // POST /api/auth/refresh {refreshToken}: a new access token AND a new refresh token (rotation);
    // the one sent stops working. 401 for an unknown, expired, logged-out or already used token
    @PostMapping("/refresh")
    public ResponseEntity<?> refreshSession(@RequestBody Map<String, String> request) {
        String clientRefreshToken = request.get("refreshToken");
        if (clientRefreshToken == null || clientRefreshToken.isEmpty())
            return ResponseEntity.status(HttpStatus.BAD_REQUEST).body("Missing refresh token");
        try {
            RefreshTokenService.Rotation rotation = refreshTokenService.rotate(clientRefreshToken);
            User user = rotation.user();
            return ResponseEntity.ok(AuthResponse.of(jwtService.generateToken(user), rotation.refreshToken(), user));
        }
        catch (SessionExpiredException ex) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body(ex.getMessage());
        }
    }

    // POST /api/auth/logout {refreshToken}: that session ends (the user's other sessions go on)
    @PostMapping("/logout")
    public ResponseEntity<?> logout(@RequestBody Map<String, String> request) {
        String clientRefreshToken = request.get("refreshToken");
        if (clientRefreshToken == null || clientRefreshToken.isEmpty())
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body("empty refresh token");
        Optional<RefreshToken> token = refreshTokenService.findByToken(clientRefreshToken);
        if (token.isEmpty())
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body("Invalid token");
        RefreshToken tokenEntity = token.get();
        tokenEntity.setRevoked(true);
        refreshTokenRepository.save(tokenEntity);
        return ResponseEntity.status(HttpStatus.ACCEPTED).body("Logged Out successfully");
    }

    // a new session: an access token (with the uid / tid / role claims) and a refresh token
    private AuthResponse session(User user) {
        RefreshToken refreshToken = refreshTokenService.generateRefreshToken(user);
        return AuthResponse.of(jwtService.generateToken(user), refreshToken.getToken(), user);
    }
}

package com.docuMind.backend.security;

import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.Optional;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.docuMind.backend.exception.SessionExpiredException;
import com.docuMind.backend.model.User;

// Refresh tokens: one per session, several sessions per user (a phone and a laptop). Each
// /api/auth/refresh rotates the token: the one presented stops working and a new one comes back.
// A rotated token presented again later is treated as stolen: every session of the user ends.
@Service
public class RefreshTokenService {

    public static final Duration LIFETIME = Duration.ofDays(7);
    // a token reused this soon after its rotation is two tabs refreshing at the same time, not a theft:
    // that request fails, the other sessions go on
    static final Duration REUSE_GRACE = Duration.ofSeconds(30);

    private final SecureRandom random = new SecureRandom();
    private final RefreshTokenRepository refreshTokenRepository;

    public RefreshTokenService(RefreshTokenRepository refreshTokenRepository) {
        this.refreshTokenRepository = refreshTokenRepository;
    }

    // a new session for the user, valid LIFETIME; the user's expired sessions are swept, the others stay
    @Transactional
    public RefreshToken generateRefreshToken(User user) {
        Instant now = Instant.now();
        refreshTokenRepository.deleteByUserAndExpiryDateBefore(user, now);
        RefreshToken refreshToken = new RefreshToken();
        refreshToken.setToken(newToken());
        refreshToken.setExpiryDate(now.plus(LIFETIME));
        refreshToken.setUser(user);
        return refreshTokenRepository.save(refreshToken);
    }

    // the session continues: its user (loaded) and its new refresh token
    public record Rotation(User user, String refreshToken) {}

    // SessionExpiredException (401) for an unknown, expired, logged-out or already rotated token.
    // noRollbackFor: revoking every session on a detected theft must survive the exception.
    @Transactional(noRollbackFor = SessionExpiredException.class)
    public Rotation rotate(String token) {
        RefreshToken current = refreshTokenRepository.findByToken(token)
            .orElseThrow(() -> new SessionExpiredException("Invalid refresh token. Please log in again."));
        Instant now = Instant.now();
        User user = current.getUser();
        if (current.isRevoked()) {
            if (current.getReplacedAt() != null && current.getReplacedAt().plus(REUSE_GRACE).isBefore(now))
                refreshTokenRepository.revokeAllByUser(user);
            throw new SessionExpiredException("Refresh token already used. Please log in again.");
        }
        if (current.getExpiryDate().isBefore(now)) {
            refreshTokenRepository.delete(current);
            throw new SessionExpiredException("Refresh token has expired. Please log in again.");
        }
        current.setRevoked(true);
        current.setReplacedAt(now);
        RefreshToken next = generateRefreshToken(user);
        user.getRole(); // loaded inside the transaction, for the access token's claims
        return new Rotation(user, next.getToken());
    }

    @Transactional(readOnly = true)
    public Optional<RefreshToken> findByToken(String token) {
        return refreshTokenRepository.findByToken(token);
    }

    // 32 random bytes, URL-safe
    private String newToken() {
        byte[] bytes = new byte[32];
        random.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }
}

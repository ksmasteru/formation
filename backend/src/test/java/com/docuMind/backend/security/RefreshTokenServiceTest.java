package com.docuMind.backend.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Duration;
import java.time.Instant;
import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.docuMind.backend.exception.SessionExpiredException;
import com.docuMind.backend.model.User;
import com.docuMind.backend.model.enums.UserRole;

// Rotation: every refresh gives a new token and ends the old one; an old token used again much
// later ends every session of the user; logging in never ends the user's other sessions.
class RefreshTokenServiceTest {

    private RefreshTokenRepository repository;
    private RefreshTokenService service;
    private User user;

    @BeforeEach
    void setUp() {
        repository = mock(RefreshTokenRepository.class);
        when(repository.save(any())).thenAnswer(call -> call.getArgument(0));
        service = new RefreshTokenService(repository);
        user = new User(null, "s@a.ma", "hash", UserRole.STUDENT);
        user.setId("s1");
    }

    private RefreshToken stored(String value, Instant expiry) {
        RefreshToken token = new RefreshToken();
        token.setToken(value);
        token.setUser(user);
        token.setExpiryDate(expiry);
        when(repository.findByToken(value)).thenReturn(Optional.of(token));
        return token;
    }

    @Test
    void aRefreshRotatesTheToken() {
        RefreshToken old = stored("old", Instant.now().plus(Duration.ofDays(3)));
        RefreshTokenService.Rotation rotation = service.rotate("old");
        assertNotEquals("old", rotation.refreshToken());
        assertTrue(old.isRevoked());
        assertEquals(user, rotation.user());
        verify(repository, never()).revokeAllByUser(any());
    }

    @Test
    void anOldTokenUsedAgainEndsEverySessionOfTheUser() {
        RefreshToken old = stored("old", Instant.now().plus(Duration.ofDays(3)));
        old.setRevoked(true);
        old.setReplacedAt(Instant.now().minus(Duration.ofMinutes(5)));
        assertThrows(SessionExpiredException.class, () -> service.rotate("old"));
        verify(repository).revokeAllByUser(user);
    }

    @Test
    void twoTabsRefreshingTogetherIsNotATheft() {
        RefreshToken old = stored("old", Instant.now().plus(Duration.ofDays(3)));
        old.setRevoked(true);
        old.setReplacedAt(Instant.now().minus(Duration.ofSeconds(2)));
        assertThrows(SessionExpiredException.class, () -> service.rotate("old"));
        verify(repository, never()).revokeAllByUser(any());
    }

    @Test
    void aLoggedOutTokenNoLongerRefreshes() {
        RefreshToken loggedOut = stored("out", Instant.now().plus(Duration.ofDays(3)));
        loggedOut.setRevoked(true); // logout: revoked, never rotated
        assertThrows(SessionExpiredException.class, () -> service.rotate("out"));
        verify(repository, never()).revokeAllByUser(any());
    }

    @Test
    void anExpiredTokenIsRefusedAndDeleted() {
        RefreshToken expired = stored("exp", Instant.now().minus(Duration.ofMinutes(1)));
        assertThrows(SessionExpiredException.class, () -> service.rotate("exp"));
        verify(repository).delete(expired);
    }

    @Test
    void anUnknownTokenIsRefused() {
        when(repository.findByToken("nope")).thenReturn(Optional.empty());
        assertThrows(SessionExpiredException.class, () -> service.rotate("nope"));
    }

    @Test
    void loggingInKeepsTheUsersOtherSessions() {
        service.generateRefreshToken(user);
        verify(repository, never()).deleteByUser(any());
        verify(repository).deleteByUserAndExpiryDateBefore(any(), any());
    }
}

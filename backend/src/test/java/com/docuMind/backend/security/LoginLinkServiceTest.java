package com.docuMind.backend.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Duration;
import java.time.Instant;
import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import com.docuMind.backend.exception.InvalidLoginLinkException;
import com.docuMind.backend.exception.InvalidRoleException;
import com.docuMind.backend.model.User;
import com.docuMind.backend.model.enums.UserRole;

// Login links are forwarded on WhatsApp: one per student, single use, 72 hours, password next.
class LoginLinkServiceTest {

    private LoginLinkRepository repository;
    private LoginLinkService service;
    private User student;

    @BeforeEach
    void setUp() {
        repository = mock(LoginLinkRepository.class);
        when(repository.save(any())).thenAnswer(call -> call.getArgument(0));
        service = new LoginLinkService(repository);
        student = new User(null, "s@a.ma", "hash", UserRole.STUDENT);
        student.setId("s1");
    }

    // the stored link for a token, as findByTokenHash would return it
    private LoginLink storedFor(LoginLinkService.CreatedLink created) {
        when(repository.findByTokenHash(anyString())).thenReturn(Optional.of(created.link()));
        return created.link();
    }

    @Test
    void aNewLinkReplacesTheStudentsPreviousOneAndLasts72Hours() {
        LoginLinkService.CreatedLink created = service.create(student, "o@a.ma");
        verify(repository).revokeActiveByUser(student);
        Duration validity = Duration.between(created.link().getCreatedAt(), created.link().getExpiresAt());
        assertEquals(Duration.ofHours(72), validity);
    }

    @Test
    void aLinkSignsInOnceAndThenAPasswordIsDue() {
        LoginLinkService.CreatedLink created = service.create(student, "o@a.ma");
        storedFor(created);
        assertEquals(student, service.signIn(created.token()));
        assertTrue(student.isMustChangePassword());
        // the forwarded copy no longer works
        assertThrows(InvalidLoginLinkException.class, () -> service.signIn(created.token()));
    }

    @Test
    void anExpiredLinkIsRefused() {
        LoginLinkService.CreatedLink created = service.create(student, "o@a.ma");
        storedFor(created).setExpiresAt(Instant.now().minusSeconds(1));
        assertThrows(InvalidLoginLinkException.class, () -> service.signIn(created.token()));
    }

    @Test
    void onlyTheTokensHashIsStored() {
        LoginLinkService.CreatedLink created = service.create(student, "o@a.ma");
        ArgumentCaptor<LoginLink> saved = ArgumentCaptor.forClass(LoginLink.class);
        verify(repository).save(saved.capture());
        assertEquals(64, saved.getValue().getTokenHash().length());
        assertTrue(!saved.getValue().getTokenHash().contains(created.token()));
    }

    @Test
    void onlyStudentsGetLinks() {
        User assistant = new User(null, "a@a.ma", "hash", UserRole.ASSISTANT);
        assertThrows(InvalidRoleException.class, () -> service.create(assistant, "o@a.ma"));
    }
}

package com.docuMind.backend.security;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.HexFormat;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.docuMind.backend.exception.InvalidLoginLinkException;
import com.docuMind.backend.exception.InvalidRoleException;
import com.docuMind.backend.model.User;
import com.docuMind.backend.model.enums.UserRole;

// Login links (docs/DESIGN.md §2.1): the owner makes one for a student (MemberService), the student
// opens <web app>/t/<token> and is signed in (AuthController /link). The links are sent over
// WhatsApp and get forwarded, so: one live link per student (a new one replaces the last), single
// use, 72 hours, and the student must choose a password right after. Only the token's SHA-256 is
// stored; the token itself is shown once, when the link is made. Only students get links, so a
// leaked link never opens an owner's or an assistant's account.
@Service
public class LoginLinkService {

    public static final Duration VALIDITY = Duration.ofHours(72);

    // 32 random bytes = 256 bits: guessing one is out of reach
    private static final int TOKEN_BYTES = 32;

    private final SecureRandom random = new SecureRandom();
    private final LoginLinkRepository loginLinkRepository;

    public LoginLinkService(LoginLinkRepository loginLinkRepository)
    {
        this.loginLinkRepository = loginLinkRepository;
    }

    // what a new link hands back: the token is in here and nowhere else
    public record CreatedLink(LoginLink link, String token) {}

    // student: already checked to be in the caller's formation (MemberService.member)
    @Transactional
    public CreatedLink create(User student, String createdBy)
    {
        if (student.getRole() != UserRole.STUDENT)
            throw new InvalidRoleException("Les liens de connexion sont réservés aux étudiants.");
        loginLinkRepository.revokeActiveByUser(student);

        byte[] bytes = new byte[TOKEN_BYTES];
        random.nextBytes(bytes);
        // URL-safe, no padding: it goes straight into the link's path
        String token = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);

        Instant now = Instant.now();
        LoginLink link = new LoginLink();
        link.setTokenHash(hash(token));
        link.setUser(student);
        link.setCreatedBy(createdBy);
        link.setCreatedAt(now);
        link.setExpiresAt(now.plus(VALIDITY));
        return new CreatedLink(loginLinkRepository.save(link), token);
    }

    // The student the link signs in as, once: the link stops working, and the student must choose a
    // password next. Refuses a link that is unknown, expired, used, replaced or cancelled.
    @Transactional
    public User signIn(String token)
    {
        if (token == null || token.isBlank())
            throw new InvalidLoginLinkException("missing login link");
        LoginLink link = loginLinkRepository.findByTokenHash(hash(token.strip()))
            .orElseThrow(() -> new InvalidLoginLinkException("unknown login link"));
        Instant now = Instant.now();
        if (link.isRevoked() || link.getLastUsedAt() != null || link.getExpiresAt().isBefore(now))
            throw new InvalidLoginLinkException("this login link no longer works");
        User student = link.getUser();
        if (student.getRole() != UserRole.STUDENT)
            throw new InvalidLoginLinkException("this login link no longer works");

        link.setLastUsedAt(now);
        link.setRevoked(true);
        student.setMustChangePassword(true);
        return student;
    }

    // the student's live link stops working
    @Transactional
    public void revoke(User student)
    {
        loginLinkRepository.revokeActiveByUser(student);
    }

    private static String hash(String token)
    {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(token.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        }
        catch (NoSuchAlgorithmException ex) {
            // every JVM ships SHA-256
            throw new IllegalStateException(ex);
        }
    }
}

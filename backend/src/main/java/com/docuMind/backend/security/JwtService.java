// Issues the access tokens at login / refresh, and reads them back on every request.
package com.docuMind.backend.security;

import java.util.Date;

import javax.crypto.SecretKey;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import com.docuMind.backend.exception.SessionExpiredException;
import com.docuMind.backend.model.User;
import com.docuMind.backend.model.enums.UserRole;

import io.jsonwebtoken.Claims;
import io.jsonwebtoken.ExpiredJwtException;
import io.jsonwebtoken.JwtBuilder;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.io.Decoders;
import io.jsonwebtoken.security.Keys;

@Component
public class JwtService {

    @Value("${app.jwt.secret}")
    private String secretKey;

    @Value("${app.jwt.expiration}")
    private long jwtExpiration;

    private SecretKey getSigningKey() {
        return Keys.hmacShaKeyFor(Decoders.BASE64.decode(secretKey));
    }

    // sub = e-mail, role = "ROLE_<UserRole>", uid = users.id, tid = the formation (absent for SUPER_ADMIN),
    // pwd = true while a password must be chosen (after a login link)
    public String generateToken(User user) {
        long now = System.currentTimeMillis();
        JwtBuilder builder = Jwts.builder()
                .subject(user.getEmail())
                .claim("role", "ROLE_" + user.getRole().name())
                .claim("uid", user.getId());
        if (user.getTenantId() != null)
            builder.claim("tid", user.getTenantId());
        if (user.isMustChangePassword())
            builder.claim("pwd", true);
        return builder
                .issuedAt(new Date(now))
                .expiration(new Date(now + jwtExpiration))
                .signWith(getSigningKey())
                .compact();
    }

    // The caller a token stands for. SessionExpiredException when it has expired (the web app then
    // refreshes it), null when it is not a valid token of ours (bad signature, malformed, unknown role).
    public AuthUser authenticate(String token) {
        try {
            Claims claims = Jwts.parser().verifyWith(getSigningKey()).build()
                    .parseSignedClaims(token).getPayload();
            String role = claims.get("role", String.class);
            if (role == null || !role.startsWith("ROLE_"))
                return null;
            return new AuthUser(claims.getSubject(), claims.get("uid", String.class),
                    claims.get("tid", String.class), UserRole.valueOf(role.substring("ROLE_".length())),
                    Boolean.TRUE.equals(claims.get("pwd", Boolean.class)));
        }
        catch (ExpiredJwtException ex) {
            throw new SessionExpiredException("Session expired please Log in");
        }
        catch (JwtException | IllegalArgumentException ex) {
            return null;
        }
    }
}

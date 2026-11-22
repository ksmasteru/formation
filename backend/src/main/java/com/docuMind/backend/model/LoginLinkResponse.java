package com.docuMind.backend.model;

import java.time.Instant;

// A new login link (POST /api/v1/members/{id}/login-link). token is only ever returned here; link is
// the full URL when the server knows the web app's address (FRONT_END_URL), null otherwise: then the
// web app builds <its origin>/t/<token>. Single use, valid until expiresAt.
public record LoginLinkResponse(String email, String token, String link, Instant expiresAt) {}

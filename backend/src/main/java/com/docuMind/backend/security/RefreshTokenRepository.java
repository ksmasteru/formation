package com.docuMind.backend.security;

import java.time.Instant;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import com.docuMind.backend.model.User;

@Repository
public interface RefreshTokenRepository extends JpaRepository<RefreshToken, Long> {

    Optional<RefreshToken> findByToken(String token);

    void deleteByUser(User user);

    // the user's sessions that ended on their own (expired), swept at each new session
    void deleteByUserAndExpiryDateBefore(User user, Instant cutoff);

    // every session of the user ends (a stolen refresh token was detected)
    @Modifying
    @Query("update RefreshToken t set t.revoked = true where t.user = :user")
    int revokeAllByUser(@Param("user") User user);
}

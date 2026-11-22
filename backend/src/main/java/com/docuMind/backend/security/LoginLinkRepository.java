package com.docuMind.backend.security;

import java.util.Optional;

import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import com.docuMind.backend.model.User;

@Repository
public interface LoginLinkRepository extends JpaRepository<LoginLink, Long> {

    // the user comes with it: signing in needs their email and role right away
    @EntityGraph(attributePaths = "user")
    Optional<LoginLink> findByTokenHash(String tokenHash);

    // the student's links that still work stop working (a new one replaces them, or the owner cancels)
    @Modifying
    @Query("update LoginLink l set l.revoked = true where l.user = :user and l.revoked = false")
    int revokeActiveByUser(@Param("user") User user);

    // a member removed from the formation: their links go with the account
    void deleteByUser(User user);
}

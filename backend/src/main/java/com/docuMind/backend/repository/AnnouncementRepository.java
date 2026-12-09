package com.docuMind.backend.repository;

import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import com.docuMind.backend.model.Announcement;

// The formation's announcements; the tenant id comes from CurrentUser
@Repository
public interface AnnouncementRepository extends JpaRepository<Announcement, String> {
    List<Announcement> findByTenantIdOrderByCreatedAtDesc(String tenantId);
    Optional<Announcement> findByIdAndTenantId(String id, String tenantId);
}

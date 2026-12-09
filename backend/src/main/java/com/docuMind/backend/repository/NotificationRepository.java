package com.docuMind.backend.repository;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import com.docuMind.backend.model.Notification;

// A user's own notifications, within their formation: the user and tenant ids come from CurrentUser
@Repository
public interface NotificationRepository extends JpaRepository<Notification, String> {

    List<Notification> findTop50ByUserIdAndTenantIdOrderByCreatedAtDesc(String userId, String tenantId);

    long countByUserIdAndTenantIdAndReadAtIsNull(String userId, String tenantId);

    Optional<Notification> findByIdAndUserIdAndTenantId(String id, String userId, String tenantId);

    // the unread notification of that group, to grow instead of adding one more
    Optional<Notification> findFirstByUserIdAndGroupKeyAndReadAtIsNull(String userId, String groupKey);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("update Notification n set n.readAt = :now where n.userId = :userId and n.tenantId = :tenantId and n.readAt is null")
    int markAllRead(@Param("userId") String userId, @Param("tenantId") String tenantId, @Param("now") Instant now);
}

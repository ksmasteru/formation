package com.docuMind.backend.model;

import java.time.Instant;
import java.util.UUID;

import com.docuMind.backend.model.enums.NotificationType;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;

// One in-app notification for one user (docs/DESIGN.md D-60): a French title and body, the page to
// open (link, a web app path), read once opened. A grouped one (groupKey, e.g. the copies sent for
// a test) stays a single unread row whose itemCount grows.
@Entity
@Table(name = "notification", indexes = @Index(name = "idx_notification_user_created", columnList = "user_id, created_at"))
public class Notification extends TenantOwned {

    @Id
    private String id;

    // users.id of who gets it
    @Column(name = "user_id", nullable = false)
    private String userId;

    // the test it is about, if any (deleted with it)
    @Column(name = "exam_id")
    private String examId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 32)
    private NotificationType type;

    @Column(nullable = false)
    private String title;

    @Column(columnDefinition = "TEXT")
    private String body;

    @Column
    private String link;

    // the announcement it tells, if any (deleted with it, D-63)
    @Column(name = "announcement_id")
    private String announcementId;

    @Column(name = "group_key")
    private String groupKey;

    @Column(name = "item_count", nullable = false)
    private int itemCount;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    // null: unread
    @Column(name = "read_at")
    private Instant readAt;

    protected Notification() {} // for JPA

    public Notification(String tenantId, String userId, String examId, NotificationType type, String groupKey) {
        this.id = UUID.randomUUID().toString();
        setTenantId(tenantId);
        this.userId = userId;
        this.examId = examId;
        this.type = type;
        this.groupKey = groupKey;
        this.itemCount = 0;
        this.createdAt = Instant.now();
    }

    // the text and the page; a grouped one counts one more item and comes back to the top
    public void update(String title, String body, String link) {
        this.title = title.length() > 255 ? title.substring(0, 254) + "…" : title;
        this.body = body;
        this.link = link;
        this.itemCount++;
        this.createdAt = Instant.now();
    }

    public void setAnnouncementId(String id) { this.announcementId = id; }

    public void markRead() {
        if (readAt == null)
            readAt = Instant.now();
    }

    public String getId()             { return id; }
    public String getUserId()         { return userId; }
    public String getExamId()         { return examId; }
    public NotificationType getType() { return type; }
    public String getTitle()          { return title; }
    public String getBody()           { return body; }
    public String getLink()           { return link; }
    public String getGroupKey()       { return groupKey; }
    public int getItemCount()         { return itemCount; }
    public Instant getCreatedAt()     { return createdAt; }
    public Instant getReadAt()        { return readAt; }
    public boolean isRead()           { return readAt != null; }
}

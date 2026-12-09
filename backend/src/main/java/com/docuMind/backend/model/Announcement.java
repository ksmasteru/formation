package com.docuMind.backend.model;

import java.time.Instant;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;

// An announcement to the whole formation (docs/DESIGN.md D-63): session dates, reminders. Written by
// the trainer or an assistant, read by every member on the Annonces page and told through the bell.
@Entity
@Table(name = "announcement", indexes = @Index(name = "idx_announcement_tenant_created", columnList = "tenant_id, created_at"))
public class Announcement extends TenantOwned {

    @Id
    private String id;

    @Column(nullable = false, length = 150)
    private String title;

    @Column(nullable = false, columnDefinition = "TEXT")
    private String body;

    // users.id of who wrote it (kept as is if the account goes)
    @Column(name = "author_id", nullable = false)
    private String authorId;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    protected Announcement() {} // for JPA

    public Announcement(String tenantId, String title, String body, String authorId) {
        this.id = UUID.randomUUID().toString();
        setTenantId(tenantId);
        this.title = title;
        this.body = body;
        this.authorId = authorId;
        this.createdAt = Instant.now();
    }

    public String getId()         { return id; }
    public String getTitle()      { return title; }
    public String getBody()       { return body; }
    public String getAuthorId()   { return authorId; }
    public Instant getCreatedAt() { return createdAt; }
}

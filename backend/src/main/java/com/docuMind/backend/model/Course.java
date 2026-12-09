package com.docuMind.backend.model;

import java.time.Instant;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;

// A course of the "Cours" tab (docs/DESIGN.md D-61): a PDF the trainer uploads under a theme (so a
// branch) and the students download. Its file (files, kind LESSON) is never chunked nor embedded.
@Entity
@Table(name = "course", indexes = @Index(name = "idx_course_tenant_created", columnList = "tenant_id, created_at"))
public class Course extends TenantOwned {

    @Id
    private String id;

    @Column(nullable = false)
    private String title;

    @Column(name = "theme_id", nullable = false)
    private String themeId;

    @Column(name = "file_id", nullable = false)
    private String fileId;

    // users.id of who uploaded it
    @Column(name = "uploaded_by", nullable = false)
    private String uploadedBy;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    protected Course() {} // for JPA

    public Course(String tenantId, String title, String themeId, String fileId, String uploadedBy) {
        this.id = UUID.randomUUID().toString();
        setTenantId(tenantId);
        this.title = title;
        this.themeId = themeId;
        this.fileId = fileId;
        this.uploadedBy = uploadedBy;
        this.createdAt = Instant.now();
    }

    public String getId()         { return id; }
    public String getTitle()      { return title; }
    public String getThemeId()    { return themeId; }
    public String getFileId()     { return fileId; }
    public String getUploadedBy() { return uploadedBy; }
    public Instant getCreatedAt() { return createdAt; }
}

package com.docuMind.backend.model;

import java.time.Instant;
import java.util.UUID;

import org.hibernate.annotations.CreationTimestamp;

import com.docuMind.backend.model.enums.FileKind;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;

// A stored file's metadata (table files). The bytes are in FileContent (same id); a COURSE file's
// text chunks and embeddings in DocumentChunks. Exam.qcm_file_id / correction_file_id point here.
@Entity
@Table(name = "files", indexes = {
    @Index(name = "idx_files_tenant_kind", columnList = "tenant_id, kind")
})
public class FileEntity extends TenantOwned {

    @Id
    private String id;

    @Column(nullable = false)
    private String name;

    @Column(nullable = false)
    private String generatedName;

    @Column(nullable = false)
    private String contentType;

    @Column(nullable = false)
    private long size;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 16)
    private FileKind kind;

    // users.id of who uploaded it
    @Column(nullable = false)
    private String uploadedBy;

    @CreationTimestamp
    @Column(nullable = false, updatable = false)
    private Instant createdAt;

    protected FileEntity() {} // for JPA

    public FileEntity(String name, String contentType, long size, FileKind kind, String tenantId, String uploadedBy) {
        this.id = UUID.randomUUID().toString();
        this.name = name;
        this.contentType = contentType;
        this.generatedName = this.id + "_" + name;
        this.size = size;
        this.kind = kind;
        this.uploadedBy = uploadedBy;
        setTenantId(tenantId);
    }

    public String getId()            { return id; }
    public String getName()          { return name; }
    public String getGeneratedName() { return generatedName; }
    public String getContentType()   { return contentType; }
    public long getSize()            { return size; }
    public FileKind getKind()        { return kind; }
    public String getUploadedBy()    { return uploadedBy; }
    public Instant getCreatedAt()    { return createdAt; }
}

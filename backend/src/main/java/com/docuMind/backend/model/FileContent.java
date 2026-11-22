package com.docuMind.backend.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

// A stored file's bytes, 1:1 with FileEntity (same id). Read only after the FileEntity has been
// found within the caller's tenant.
@Entity
@Table(name = "file_contents")
public class FileContent {

    @Id
    private String id;

    // bytea (not @Lob, which PostgreSQL stores as a large object that deleting the row leaves behind)
    @Column(nullable = false)
    private byte[] data;

    protected FileContent() {} // for JPA

    public FileContent(String id, byte[] data) {
        this.id = id;
        this.data = data;
    }

    public String getId()   { return id; }
    public byte[] getData() { return data; }
}
